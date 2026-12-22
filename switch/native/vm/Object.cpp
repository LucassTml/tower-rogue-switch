#include "java/lang/Thread.h"
#include "Clearwing.h"

#include "java/lang/Object.h"
#include "java/lang/Cloneable.h"
#include "java/lang/CloneNotSupportedException.h"

#include <cstring>
#include <string>

extern "C" {

bool initialized_java_lang_Object;

void clinit_java_lang_Object(jcontext ctx) {
}

void mark_java_lang_Object(jobject object, jint mark, jint depth) {
    if (object and object->gcMark >= GC_MARK_START)
        object->gcMark = mark;
}

void init_java_lang_Object(jcontext ctx, jobject self) {
}

jint M_java_lang_Object_hashCode_R_int(jcontext ctx, jobject self) {
    return (jint) ((uintptr_t) self >> 4) * 0x9E3779B1u >> 1;
}

jbool M_java_lang_Object_equals_java_lang_Object_R_boolean(jcontext ctx, jobject self, jobject other) {
    return self == other;
}

jobject M_java_lang_Object_clone_R_java_lang_Object(jcontext ctx, jobject self) {
    if (!isInstance(ctx, NULL_CHECK(self), &class_java_lang_Cloneable))
        constructAndThrow<&class_java_lang_CloneNotSupportedException, init_java_lang_CloneNotSupportedException>(ctx);
    jtype frame[1];
    static constexpr FrameInfo frameInfo { "java/lang/Object:clone", 1 };
    FrameGuard frameRef{ ctx, &frameInfo, frame };
    frame[0].o = self;
    auto cloned = gcAlloc(ctx, (jclass)self->clazz);
    memcpy((char *)cloned + sizeof(java_lang_Object), (char *)self + sizeof(java_lang_Object), ((jclass)self->clazz)->size - sizeof(java_lang_Object));
    return cloned;
}

jobject M_java_lang_Object_getClass_R_java_lang_Class(jcontext ctx, jobject self) {
    return (jobject) self->clazz;
}

jobject M_java_lang_Object_toString_R_java_lang_String(jcontext ctx, jobject self) {
    auto string = std::string("Object$") + std::to_string((intptr_t) self);
    return (jobject) stringFromNative(ctx, string.c_str());
}

void M_java_lang_Object_finalize(jcontext ctx, jobject self) {
}

void M_java_lang_Object_notify(jcontext ctx, jobject self) {
    monitorOwnerCheck(ctx, self);
    std::lock_guard<std::mutex> lock(monitorOf(self)->conditionMutex);
    monitorOf(self)->condition.notify_one();
}

void M_java_lang_Object_notifyAll(jcontext ctx, jobject self) {
    monitorOwnerCheck(ctx, self);
    std::lock_guard<std::mutex> lock(monitorOf(self)->conditionMutex);
    monitorOf(self)->condition.notify_all();
}

/// Waits for a notify, for at most the given time unless it is 0.
static void waitFor(jcontext ctx, jobject self, std::chrono::nanoseconds time) {
    monitorOwnerCheck(ctx, self);
    interruptedCheck(ctx);
    auto monitor = monitorOf(self);
    ctx->lock.lock();
    ctx->blockedBy = self;
    ctx->lock.unlock();
    int depth = monitor->depth;
    bool joined = self != (jobject) ctx->thread && isInstance(ctx, self, &class_java_lang_Thread);
    {
        // Taken before the monitor is given up, so a notify in between is not lost
        std::unique_lock<std::mutex> lock(monitor->conditionMutex);
        monitor->depth = 0;
        monitor->owner = nullptr;
        for (int i = 0; i < depth; i++) monitor->lock.unlock();
        enterBlocked(ctx);
        // The condition is about this very object for join(), and an interrupt may have come before the lock was taken
        bool over = ((jthread) ctx->thread)->F_interrupted || (joined && !((jthread) self)->F_alive);
        if (over) ;
        else if (time.count() > 0) monitor->condition.wait_for(lock, time);
        else monitor->condition.wait(lock);
    }
    for (int i = 0; i < depth; i++) monitor->lock.lock();
    leaveBlocked(ctx);
    monitor->owner = ctx;
    monitor->depth = depth;
    ctx->lock.lock();
    ctx->blockedBy = nullptr;
    ctx->lock.unlock();
    SAFEPOINT();
    interruptedCheck(ctx);
}

void M_java_lang_Object_wait(jcontext ctx, jobject self) {
    waitFor(ctx, self, std::chrono::nanoseconds(0));
}

void M_java_lang_Object_wait_long(jcontext ctx, jobject self, jlong millis) {
    waitFor(ctx, self, std::chrono::milliseconds(millis));
}

void M_java_lang_Object_wait_long_int(jcontext ctx, jobject self, jlong millis, jint nanos) {
    waitFor(ctx, self, std::chrono::milliseconds(millis) + std::chrono::nanoseconds(nanos));
}

static void *vtable_java_lang_Object[] {
        (void *) M_java_lang_Object_hashCode_R_int,
        (void *) M_java_lang_Object_equals_java_lang_Object_R_boolean,
        (void *) M_java_lang_Object_clone_R_java_lang_Object,
        (void *) M_java_lang_Object_getClass_R_java_lang_Class,
        (void *) M_java_lang_Object_toString_R_java_lang_String,
        (void *) M_java_lang_Object_finalize,
        (void *) M_java_lang_Object_notify,
        (void *) M_java_lang_Object_notifyAll,
        (void *) M_java_lang_Object_wait,
        (void *) M_java_lang_Object_wait_long,
        (void *) M_java_lang_Object_wait_long_int,
};

static MethodMetadata methodMetadata[] {
        { "<init>", (intptr_t) init_java_lang_Object, 0, "()V", 0x400 },
        { "hashCode", (intptr_t) M_java_lang_Object_hashCode_R_int, 0, "()I", 0x400 },
        { "equals", (intptr_t) M_java_lang_Object_equals_java_lang_Object_R_boolean, 1, "(Ljava/lang/Object;)Z", 0x400 },
        { "clone", (intptr_t) M_java_lang_Object_clone_R_java_lang_Object, 2, "()Ljava/lang/Object;", 0x400 },
        { "getClass", (intptr_t) M_java_lang_Object_getClass_R_java_lang_Class, 3, "()Ljava/lang/Class;", 0x400 },
        { "toString", (intptr_t) M_java_lang_Object_toString_R_java_lang_String, 4, "()Ljava/lang/String;", 0x400 },
        { "finalize", (intptr_t) M_java_lang_Object_finalize, 5, "()V", 0x400 },
        { "notify", (intptr_t) M_java_lang_Object_notify, 6, "()V", 0x400 },
        { "notifyAll", (intptr_t) M_java_lang_Object_notifyAll, 7, "()V", 0x400 },
        { "wait", (intptr_t) M_java_lang_Object_wait, 8, "()V", 0x400 },
        { "wait", (intptr_t) M_java_lang_Object_wait_long, 9, "(J)V", 0x400 },
        { "wait", (intptr_t) M_java_lang_Object_wait_long_int, 10, "(JI)V", 0x400 },
};

Class class_java_lang_Object {
        .nativeName = (intptr_t) "java/lang/Object",
        .parentClass = (intptr_t) nullptr,
        .size = sizeof(java_lang_Object),
        .classVtable = (intptr_t) vtable_java_lang_Object,
        .staticInitializer = (intptr_t) clinit_java_lang_Object,
        .markFunction = (intptr_t) mark_java_lang_Object,
        .primitive = false,
        .arrayDimensions = 0,
        .componentClass = (intptr_t) nullptr,
        .access = 0x400,
        .interfaceCount = 0,
        .nativeInterfaces = (intptr_t) nullptr,
        .fieldCount = 0,
        .nativeFields = (intptr_t) nullptr,
        .methodCount = 12,
        .nativeMethods = (intptr_t) methodMetadata,
        .anonymous = false,
        .synthetic = false,
};

static bool registered_java_lang_Object = registerClass(&class_java_lang_Object);

}
