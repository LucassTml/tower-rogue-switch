#include "Array.hpp"
#include "java/lang/Object.h"
#include "java/lang/NegativeArraySizeException.h"
#include <map>
#include <vector>
#include <mutex>
#include <cstring>

extern "C" {

void clinit_array(jcontext ctx) {
}

void mark_array(jobject object, jint mark, jint depth) {
    if (!object || (depth > GC_DEPTH_ALWAYS && (object->gcMark < GC_MARK_START || object->gcMark == mark)))
        return;
    if (depth > MAX_GC_MARK_DEPTH) {
        markDeepObject(object);
        return;
    }
    if (object->gcMark >= GC_MARK_START)
        object->gcMark = mark;
    if (((jclass) ((jclass) object->clazz)->componentClass)->primitive)
        return;
    auto array = (jarray) object;
    for (int i = 0; i < array->length; i++) {
        auto child = ((jobject *) array->data)[i];
        if (child)
            ((gc_mark_ptr) ((jclass) child->clazz)->markFunction)(child, mark, depth + 1);
    }
}

jobject array_clone_R_java_lang_Object(jcontext ctx, jobject self) {
    auto array = (jarray) NULL_CHECK(self);
    auto clazz = (jclass) self->clazz;
    auto componentClass = (jclass) clazz->componentClass;
    jtype frame[1];
    static constexpr FrameInfo frameInfo { "array:clone", 1 };
    FrameGuard frameRef{ ctx, &frameInfo, frame };
    frame[0].o = self;
    auto copy = createArray(ctx, componentClass, array->length);
    memcpy(copy->data, array->data, componentClass->primitive ? array->length * componentClass->size : array->length * sizeof(jobject));
    return (jobject) copy;
}

void array_finalize(jcontext ctx, jobject self) {
}

void *vtable_array[]{
        (void *) M_java_lang_Object_hashCode_R_int,
        (void *) M_java_lang_Object_equals_java_lang_Object_R_boolean,
        (void *) array_clone_R_java_lang_Object,
        (void *) M_java_lang_Object_getClass_R_java_lang_Class,
        (void *) M_java_lang_Object_toString_R_java_lang_String,
        (void *) array_finalize,
        (void *) M_java_lang_Object_notify,
        (void *) M_java_lang_Object_notifyAll,
        (void *) M_java_lang_Object_wait,
        (void *) M_java_lang_Object_wait_long,
        (void *) M_java_lang_Object_wait_long_int,
};

static jclass findArrayClass(jclass componentType, int dimensions);

/// Gets an array class for the provided type. Does not throw exceptions.
jclass getArrayClass(jclass componentType, int dimensions) {
    // The common case without the lock
    thread_local struct { jclass type, array; } recent[64];
    auto &known = recent[((uintptr_t) componentType >> 4) & 63];
    if (dimensions == 1 && known.type == componentType) CPP_LIKELY
        return known.array;
    auto found = findArrayClass(componentType, dimensions);
    if (dimensions == 1) known = { componentType, found };
    return found;
}

static jclass findArrayClass(jclass componentType, int dimensions) {
    static std::mutex mutex;
    static std::map<jclass, std::vector<jclass>> arrayClasses;

    // Find non-array component type
    while (componentType->arrayDimensions > 0) {
        componentType = (jclass) componentType->componentClass;
        dimensions++;
    }

    std::lock_guard guard(mutex);

    auto it = arrayClasses.find(componentType);
    if (it != arrayClasses.end() && (int)it->second.size() >= dimensions)
        return it->second[dimensions - 1];

    auto &vector = arrayClasses[componentType];
    while ((int)vector.size() < dimensions) {
        auto component = vector.empty() ? componentType : vector.back();
        auto componentNameLength = strlen((const char *) component->nativeName);
        auto name = new char[componentNameLength + 2]; // Not zero initialized, memcpy handles null terminator
        name[0] = '[';
        memcpy(name + 1, (const char *) component->nativeName, componentNameLength + 1);
        vector.emplace_back(new Class{
                .nativeName = (jref) name,
                .parentClass = (jref) &class_java_lang_Object,
                .size = (jint) sizeof(Array),
                .classVtable = (jref) vtable_array,
                .staticInitializer = (jref) clinit_array,
                .markFunction = (jref) mark_array,
                .arrayDimensions = (jint) vector.size() + 1,
                .componentClass = (jref) component,
                .access = 0x400,
                .interfaceCount = 0, // Todo: Cloneable
                .nativeInterfaces = (jref) nullptr,
                .fieldCount = 0,
                .nativeFields = (jref) nullptr,
                .methodCount = 0,
                .nativeMethods =  (jref) nullptr,
        });
        registerClass(vector.back());
    }

    return vector[dimensions - 1];
}

static jarray plainArray(jcontext ctx, jclass type, int64_t length) {
    if (length < 0)
        constructAndThrow<&class_java_lang_NegativeArraySizeException, init_java_lang_NegativeArraySizeException>(ctx);
    auto array = (jarray) gcAllocArray(ctx, getArrayClass(type, 1), length * (type->primitive ? type->size : (int64_t) sizeof(jobject)));
    array->length = (int) length;
    return array;
}

/// Creates a new multi-dimensional array. Throws exceptions.
extern "C++" jarray createMultiArray(jcontext ctx, jclass type, const std::vector<int> &dimensions) {
    nullCheck(ctx, (jobject) type);
    if (dimensions.size() == 1)
        return plainArray(ctx, type, dimensions[0]);
    // type is the innermost element type; the element here has one dimension less
    jtype frame[1]{};
    static constexpr FrameInfo frameInfo { "array", 1 };
    FrameGuard frameRef{ ctx, &frameInfo, frame };
    auto array = plainArray(ctx, getArrayClass(type, (int) dimensions.size() - 1), dimensions[0]);
    frame[0].o = (jobject) array;
    auto inner = std::vector<int>(dimensions.begin() + 1, dimensions.end());
    for (int i = 0; i < dimensions[0]; i++)
        ((jobject *) array->data)[i] = (jobject) createMultiArray(ctx, type, inner);
    return array;
}

/// Creates a new array. Throws exceptions.
jarray createArray(jcontext ctx, jclass type, int length) {
    return plainArray(ctx, nullCheck(ctx, type), length);
}

jarray createArrayProtected(jcontext ctx, jclass type, int length) {
    return (jarray)protectObject((jobject)createArray(ctx, type, length));
}

jarray createArrayEternal(jcontext ctx, jclass type, int length) {
    return (jarray)makeEternal((jobject)createArray(ctx, type, length));
}

}
