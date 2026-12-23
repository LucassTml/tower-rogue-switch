#include "Clearwing.h"

#include "java/lang/String.h"
#include "java/lang/Class.h"
#include "java/lang/Thread.h"
#include "java/lang/ClassCastException.h"
#include "java/lang/ArithmeticException.h"
#include "java/lang/InterruptedException.h"
#include "java/lang/NoSuchMethodError.h"
#include "java/lang/RuntimeException.h"
#include "java/lang/NullPointerException.h"
#include "java/lang/IllegalMonitorStateException.h"
#include "java/lang/IllegalArgumentException.h"
#include "java/lang/IndexOutOfBoundsException.h"
#include "java/lang/OutOfMemoryError.h"
#include "java/lang/StackOverflowError.h"
#include "java/io/IOException.h"
#include "java/lang/Byte.h"
#include "java/lang/Short.h"
#include "java/lang/Character.h"
#include "java/lang/Integer.h"
#include "java/lang/Long.h"
#include "java/lang/Float.h"
#include "java/lang/Double.h"
#include "java/lang/Boolean.h"
#include "java/lang/Number.h"
#include <java/nio/ByteBuffer.h>
#include <java/lang/ref/WeakReference.h>
#include <java/lang/reflect/Method.h>


#include <set>
#include <map>
#include <vector>
#include <mutex>
#include <iostream>
#include <cstring>
#include <locale>
#include <codecvt>
#include <atomic>
#include <unordered_set>
#include <cstdarg>
#include <ranges>
#include <chrono>
#include <thread>

static_assert(sizeof(Class) == sizeof(java_lang_Class)); // Loosely ensure generated Class structure matches native representation
static_assert(std::alignment_of<java_lang_Object>() == std::alignment_of<jlong>()); // Embedding Object in type struct should not add padding

static std::unordered_set<jobject> *rootObjects; // Eternal objects, and protected ones that changed threads
static std::mutex rootsLock;
static jthread collectionThread;
static std::map<std::string, jclass> *classes;
static std::recursive_mutex criticalLock;
static std::mutex *registryMutex;
static std::vector<jcontext> threadContexts;
static bool vmInitialized;
static std::atomic_bool exiting;
static thread_local jcontext threadContext;


jmonitor monitorOf(jobject object) {
    auto monitor = __atomic_load_n(&object->monitor, __ATOMIC_ACQUIRE);
    if (monitor) CPP_LIKELY
        return (jmonitor) monitor;
    auto fresh = (jref) new ObjectMonitor;
    if (__atomic_compare_exchange_n(&object->monitor, &monitor, fresh, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE))
        return (jmonitor) fresh;
    delete (jmonitor) fresh;
    return (jmonitor) monitor;
}

static std::recursive_mutex clinitLock;

ClinitGuard::ClinitGuard(jcontext ctx, bool &started, bool &done) : done(done) {
    if (!clinitLock.try_lock()) {
        enterBlocked(ctx);
        clinitLock.lock();
        leaveBlocked(ctx);
    }
    run = !started;
    started = true;
    if (!run) clinitLock.unlock();
}

ClinitGuard::~ClinitGuard() {
    if (!run) return;
    __atomic_store_n(&done, true, __ATOMIC_RELEASE);
    clinitLock.unlock();
}

void platformThreadStart(const char *name);

extern "C" {

bool suspendVM;

void collectionThreadFunc(jcontext ctx);

static void markPrimitive(jobject object, jint mark, jint depth) {}

static void clinitPrimitive(jcontext ctx) {}

// Todo: Extend `Type`
Class class_byte { .nativeName = (intptr_t)"B", .size = sizeof(jbyte), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_char { .nativeName = (intptr_t)"C", .size = sizeof(jchar), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_short { .nativeName = (intptr_t)"S", .size = sizeof(jshort), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_int { .nativeName = (intptr_t)"I", .size = sizeof(jint), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_long { .nativeName = (intptr_t)"J", .size = sizeof(jlong), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_float { .nativeName = (intptr_t)"F", .size = sizeof(jfloat), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_double { .nativeName = (intptr_t)"D", .size = sizeof(jdouble), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_boolean { .nativeName = (intptr_t)"Z", .size = sizeof(jbool), .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };
Class class_void { .nativeName = (intptr_t)"V", .size = 0, .staticInitializer = (intptr_t) clinitPrimitive, .markFunction = (intptr_t) markPrimitive, .primitive = true, .access = 0x400 };

void runVM(main_ptr entrypoint) {
    auto mainContext = initVM();

    auto thread = (jthread) gcAllocEternal(mainContext, &class_java_lang_Thread); // Todo: Ensure all fields are set, since constructor isn't called
    thread->F_nativeContext = (intptr_t) mainContext;
    mainContext->thread = thread;
    thread->F_entrypoint = (intptr_t) entrypoint;
    thread->F_name = (intptr_t) stringFromNative(mainContext, "Main");
    threadEntrypoint(mainContext, thread);

    shutdownVM(mainContext);
}

bool isExiting() {
    return exiting;
}

/// After runVM: waits for the threads to be gone. False when one is stuck.
bool joinThreads() {
    bool all = true;
    for (auto context : threadContexts) {
        if (!context->nativeThread || !context->nativeThread->joinable()) continue;
        if (context->dead) context->nativeThread->join();
        else all = false;
    }
    return all;
}

jcontext initVM() {
    if (vmInitialized) {
        // Todo: Clean up all VM state (Global members, static class members)
        // Todo: Clean up all existing objects (Excluding classes and other ephemeral objects)
    } else {
        registerClass(&class_byte);
        registerClass(&class_char);
        registerClass(&class_short);
        registerClass(&class_int);
        registerClass(&class_long);
        registerClass(&class_float);
        registerClass(&class_double);
        registerClass(&class_boolean);
        registerClass(&class_void);
    }
    vmInitialized = true;

    auto mainContext = createContext();
    attachThread(mainContext);

    jcontext collectionCtx = createContext();
    collectionThread = (jthread) gcAllocEternal(mainContext, &class_java_lang_Thread); // Todo: Ensure all fields are set, since constructor isn't called
    collectionThread->F_nativeContext = (intptr_t) collectionCtx;
    collectionCtx->thread = collectionThread;
    collectionThread->F_started = true;
    collectionThread->F_name = (intptr_t) stringFromNative(mainContext, "GC");
    collectionCtx->nativeThread = new std::thread;
    *collectionCtx->nativeThread = std::thread(collectionThreadFunc, collectionCtx);

    return mainContext;
}

void shutdownVM(jcontext ctx) {
    if (exiting) return;
    exiting = true;
    if (ctx) {
        ctx->dead = true;
        ctx->suspended = true;
    }
    auto timeout = std::chrono::system_clock::now() + std::chrono::seconds(3);
    while (std::chrono::system_clock::now() < timeout) {
        __atomic_store_n(&suspendVM, true, __ATOMIC_SEQ_CST);
        bool done = true;
        for (auto threadContext : threadContexts) { // Todo: Should be locked for
            if (threadContext->dead) continue;
            done = false;
            threadContext->lock.lock();
            if (threadContext->blockedBy)
                monitorOf(threadContext->blockedBy)->condition.notify_all();
            threadContext->lock.unlock();
        }
        if (done)
            break;
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    }
}

void attachThread(jcontext ctx) {
    ctx->stackBase = (char *) __builtin_frame_address(0);
    threadContext = ctx;
}

void detachThread() {
    threadContext = nullptr;
}

jcontext getThreadContext() {
    return threadContext;
}

/// Registers a class and populates its object fields. Does not throw exceptions.
bool registerClass(jclass clazz) {
    extern void *vtable_java_lang_Class[];

    if (!registryMutex)
        registryMutex = new std::mutex;
    registryMutex->lock();
    if (!classes)
        classes = new std::map<std::string, jclass>;
    (*classes)[(const char *) (intptr_t) clazz->nativeName] = clazz;
    clazz->parent = {
            .clazz = (intptr_t) &class_java_lang_Class,
            .gcMark = GC_MARK_ETERNAL,
            .vtable = (intptr_t) vtable_java_lang_Class,
            .monitor = 0,
    };

    auto instanceCache = new std::unordered_set<jclass>;
    auto interfaceCache = new std::unordered_map<jclass, std::vector<int>>;
    std::function<void(jclass)> processClass;
    processClass = [&](jclass cls) {
        if (cls != clazz && cls->access & 0x0200) { // ACC_INTERFACE
            std::vector<int> offsets(cls->methodCount);
            for (int i = 0; i < cls->methodCount; i++) {
                auto &metadata = ((MethodMetadata *) cls->nativeMethods)[i];
                if (metadata.access & 0x8) { // ACC_STATIC
                    offsets[i] = -1;
                    continue;
                }
                int found = -1;
                for (int j = 0; j < clazz->vtableSize; j++) {
                    auto entry = ((VtableEntry *) clazz->vtableEntries)[j];
                    if (strcmp(entry.name, metadata.name) != 0 or strcmp(entry.desc, metadata.desc) != 0)
                        continue;
                    found = j;
                    break;
                }
                offsets[i] = found;
            }
            (*interfaceCache)[cls] = std::move(offsets);
        }

        instanceCache->emplace(cls);
        if (cls->parentClass)
            processClass((jclass)cls->parentClass);
        for (int i = 0; i < cls->interfaceCount; i++)
            processClass(((jclass *)cls->nativeInterfaces)[i]);
    };
    processClass(clazz);
    clazz->instanceOfCache = (intptr_t) instanceCache;
    clazz->interfaceCache = (intptr_t) interfaceCache;

    registryMutex->unlock();
    return true;
}

extern "C++" int findInterfaceMethod(jcontext ctx, jclass type, jclass interface, int method) {
    auto cache = (std::unordered_map<jclass, std::vector<int>> *) type->interfaceCache;
    auto it = cache->find(interface);
    int offset = it != cache->end() && method < (int) it->second.size() ? it->second[method] : -1;
    if (offset < 0)
        throwNoSuchMethod(ctx);
    return offset;
}

/// Retrieves a class or nullptr if one is not found. Does not throw exceptions.
jclass classForName(const char *name) {
    try {
        return classes->at(name); // This is thread-safe
    } catch (std::out_of_range &ex) {
        return nullptr;
    }
}

void instMultiANewArray(jcontext ctx, jtype *&sp, jclass type, int dimensionCount) {
    std::vector<int> dimensions;
    for (int i = 0; i < dimensionCount; i++)
        dimensions.push_back((int)(--sp)->i);
    std::reverse(dimensions.begin(), dimensions.end());
    (sp++)->o = (jobject) createMultiArray(ctx, type, dimensions);
}

/// UTF-8 to UTF-16; broken input becomes U+FFFD.
extern "C++" std::u16string utf16(const char *s, size_t length) {
    std::u16string out;
    out.reserve(length);
    auto u = (const unsigned char *) s;
    for (size_t i = 0; i < length;) {
        unsigned c = u[i++];
        if (c < 0x80) {
            out += (char16_t) c;
            continue;
        }
        int more = c >= 0xF0 && c < 0xF5 ? 3 : c >= 0xE0 ? 2 : c >= 0xC2 && c < 0xE0 ? 1 : 0;
        unsigned v = more == 3 ? c & 7 : more == 2 ? c & 15 : c & 31;
        if (c >= 0xF5) more = 0;
        bool good = more > 0;
        for (int k = 0; k < more && good; k++) {
            if (i < length && (u[i] & 0xC0) == 0x80) v = v << 6 | (u[i++] & 63);
            else good = false;
        }
        if (!good) out += (char16_t) 0xFFFD;
        else if (v >= 0x10000) {
            out += (char16_t) (0xD800 + ((v - 0x10000) >> 10));
            out += (char16_t) (0xDC00 + ((v - 0x10000) & 0x3FF));
        } else out += (char16_t) v;
    }
    return out;
}

extern "C++" std::string utf8(const char16_t *s, size_t length) {
    std::string out;
    out.reserve(length);
    for (size_t i = 0; i < length; i++) {
        unsigned c = s[i];
        if (c >= 0xD800 && c < 0xDC00 && i + 1 < length && s[i + 1] >= 0xDC00 && s[i + 1] < 0xE000)
            c = 0x10000 + ((c - 0xD800) << 10) + (s[++i] - 0xDC00);
        else if (c >= 0xD800 && c < 0xE000) c = '?';
        if (c < 0x80) out += (char) c;
        else if (c < 0x800) {
            out += (char) (0xC0 | c >> 6);
            out += (char) (0x80 | (c & 63));
        } else if (c < 0x10000) {
            out += (char) (0xE0 | c >> 12);
            out += (char) (0x80 | (c >> 6 & 63));
            out += (char) (0x80 | (c & 63));
        } else {
            out += (char) (0xF0 | c >> 18);
            out += (char) (0x80 | (c >> 12 & 63));
            out += (char) (0x80 | (c >> 6 & 63));
            out += (char) (0x80 | (c & 63));
        }
    }
    return out;
}

static jstring stringFromChars(jcontext ctx, const char16_t *chars, size_t length, bool protect) {
    auto inst = (jstring) gcAllocProtected(ctx, &class_java_lang_String);
    inst->F_value = (intptr_t) createArray(ctx, &class_char, (int) length);
    if (!protect)
        unprotectObject((jobject)inst);
    inst->F_count = (int) length;
    memcpy(((jarray) inst->F_value)->data, chars, length * 2);
    return inst;
}

static jstring createString(jcontext ctx, const char *string, int length, bool protect) {
    auto encoded = utf16(string, length);
    return stringFromChars(ctx, encoded.data(), encoded.length(), protect);
}

/// Creates a string from a native string. Throws exceptions.
jstring stringFromNative(jcontext ctx, const char *string) {
    return createString(ctx, string, (int)strlen(string), false);
}

/// Creates a string from a native string. Throws exceptions.
jstring stringFromNativeLength(jcontext ctx, const char *string, int length) {
    return createString(ctx, string, length, false);
}

jstring stringFromNativeProtected(jcontext ctx, const char *string) {
    return createString(ctx, string, (int)strlen(string), true);
}

jstring stringFromNativeEternal(jcontext ctx, const char *string) {
    auto str = createString(ctx, string, (int)strlen(string), false);
    makeEternal((jobject)str);
    return str;
}

/// Creates a string from a StringLiteral. Throws exceptions.
jstring createStringLiteral(jcontext ctx, StringLiteral literal) {
    static std::map<const char *, jstring> pool;
    static std::mutex lock;
    auto &known = ctx->literals[((uintptr_t) literal.string >> 2 ^ (uintptr_t) literal.string >> 11) & 1023];
    if (known.text == literal.string) return known.value;
    jstring value{};
    std::lock_guard guard{ lock };
    auto it = pool.find(literal.string);
    if (it != pool.end()) {
        value = it->second;
    } else {
        value = createString(ctx, literal.string, literal.length, false);
        makeEternal((jobject)value);
        makeEternal((jobject)value->F_value);
        pool[literal.string] = value;
    }
    known = { literal.string, value };
    return value;
}

/// Returns a native string tied to the lifespan of the string object. Throws exceptions.
const char *stringToNative(jcontext ctx, jstring string) {
    static std::mutex lock;
    NULL_CHECK(string);
    std::lock_guard guard(lock);
    if (!string->F_nativeString) {
        auto text = utf8((const char16_t *) ((jarray) string->F_value)->data, string->F_count);
        auto copy = new char[text.length() + 1];
        memcpy(copy, text.c_str(), text.length() + 1);
        string->F_nativeString = (intptr_t) copy;
    }
    return (const char *) string->F_nativeString;
}

jstring concatStringsRecipe(jcontext ctx, const char *recipe, int argCount, ...) {
    va_list args;
    va_start(args, argCount);
    std::u16string text;
    int term = 0;
    const char *from = recipe;
    for (const char *it = recipe;; it++) {
        if (*it && *it != 0x1 && *it != 0x2) continue;
        if (it != from) text += utf16(from, it - from);
        if (!*it) break;
        from = it + 1;
        if (term++ >= argCount) throw std::runtime_error("Not enough args for string recipe");
        auto obj = va_arg(args, jobject);
        auto string = !obj ? nullptr : obj->clazz == (intptr_t) &class_java_lang_String ? (jstring) obj
                : (jstring) invokeVirtual<func_java_lang_Object_toString_R_java_lang_String, VTABLE_java_lang_Object_toString_R_java_lang_String>(ctx, obj);
        if (string) text.append((const char16_t *) ((jarray) string->F_value)->data, string->F_count);
        else text += u"null";
    }
    va_end(args);
    return stringFromChars(ctx, text.data(), text.length(), false);
}

/// Returns whether a provided `assignee` is an instance of or inherits from `type`. Does not throw exceptions.
bool isAssignableFrom(jcontext ctx, jclass type, jclass assignee) {
    if (type == assignee || type == &class_java_lang_Object)
        return true;

    if (type->arrayDimensions > 0 and assignee->arrayDimensions > 0)
        return isAssignableFrom(ctx, (jclass) type->componentClass, (jclass) assignee->componentClass);

    return ((std::unordered_set<jclass> *)assignee->instanceOfCache)->contains(type);
}

/// Checks whether an object is an instance or inherits from a given type. Does not throw exceptions.
bool isInstance(jcontext ctx, jobject object, jclass type) {
    if (!object)
        return false;
    auto own = (jclass) object->clazz;
    if (own == type || type == &class_java_lang_Object)
        return true;
    auto &entry = ctx->typeCache[(((uintptr_t) own >> 4) ^ ((uintptr_t) type >> 3) * 31) & 511];
    if (entry.type != type || entry.object != own) CPP_UNLIKELY
        entry = { type, own, isAssignableFrom(ctx, type, own) };
    return entry.result;
}

void recordStack(jcontext ctx);

#include "heap.inc"

/// Creates a new context. Does not throw exceptions.
jcontext createContext() {
    auto context = new Context;
    context->nativeThread = nullptr;
    acquireCriticalLock();
    threadContexts.emplace_back(context);
    releaseCriticalLock();
    return context;
}

/// Destroys a context. Does not throw exceptions.
void destroyContext(jcontext context) {
    acquireCriticalLock();
    std::erase(threadContexts, context);
    releaseCriticalLock();
    delete context;
}

void initializeJniClasses(jcontext ctx) {
}

// Acquires the global critical lock. Does not throw exceptions.
void acquireCriticalLock() {
    criticalLock.lock();
}

/// Releases the global critical lock. Does not throw exceptions.
void releaseCriticalLock() {
    criticalLock.unlock();
}

/// Notes where this thread's stack is and what its registers hold: an object may be known only there.
__attribute__((noinline)) void recordStack(jcontext ctx) {
#if defined(__aarch64__)
    asm volatile("stp x19, x20, [%0]\n stp x21, x22, [%0, #16]\n stp x23, x24, [%0, #32]\n stp x25, x26, [%0, #48]\n stp x27, x28, [%0, #64]\n str x29, [%0, #80]"
            : : "r"(ctx->registers) : "memory");
#else
    asm volatile("movq %%rbx, (%0)\n movq %%rbp, 8(%0)\n movq %%r12, 16(%0)\n movq %%r13, 24(%0)\n movq %%r14, 32(%0)\n movq %%r15, 40(%0)"
            : : "r"(ctx->registers) : "memory");
#endif
    ctx->stackLow = (char *) __builtin_frame_address(0);
}

/// What every thread is doing, innermost method first, for reports about crashes and freezes. Takes no locks: it may be
/// called when everything is stuck, so what it reads may be changing.
int describeThreads(char *out, int size) {
    int n = 0;
    auto add = [&](const char *format, auto... args) { if (n < size - 1) n += std::max(0, std::min(size - 1 - n, snprintf(out + n, size - n, format, args...))); };
    if (size > 0) out[0] = 0;
    for (size_t t = 0; t < threadContexts.size(); t++) {
        auto ctx = threadContexts[t];
        if (!ctx || ctx->dead) continue;
        int depth = std::clamp(ctx->stackDepth, 0, MAX_STACK_DEPTH - 1);
        add("thread %d%s%s:", (int) t, ctx == threadContext ? " (this one)" : "", ctx->suspended ? ", waiting" : "");
        for (int i = depth - 1; i >= 0 && i >= depth - 14; i--) {
            auto info = ctx->frames[i].info;
            int at = ctx->frames[i].location;
            if (!info || !info->method) continue;
            auto name = strstr(info->method, "towerrogue/");
            add(" %s:%d", name ? name + 11 : info->method, at >= 0 && at < info->locationCount ? info->locations[at].lineNumber : -1);
        }
        add("%s", "\n");
    }
    return n;
}

/// Suspends a thread while the VM is suspended. Does not throw exceptions.
void safepointSuspend(jcontext ctx) {
    enterBlocked(ctx);
    leaveBlocked(ctx);
    if (exiting) throw ExitException();
}

void enterBlocked(jcontext ctx) {
    recordStack(ctx);
    __atomic_store_n(&ctx->suspended, true, __ATOMIC_SEQ_CST);
}

void leaveBlocked(jcontext ctx) {
    while (true) {
        while (__atomic_load_n(&suspendVM, __ATOMIC_SEQ_CST) && !exiting)
            std::this_thread::sleep_for(std::chrono::microseconds(200));
        // The collector sets suspendVM and then looks at suspended; this does it the other way round, so one of them notices.
        __atomic_store_n(&ctx->suspended, false, __ATOMIC_SEQ_CST);
        if (exiting || !__atomic_load_n(&suspendVM, __ATOMIC_SEQ_CST)) return;
        __atomic_store_n(&ctx->suspended, true, __ATOMIC_SEQ_CST);
    }
}

jobject clearCurrentException(jcontext ctx) {
    auto exception = ctx->currentException;
    ctx->currentException = nullptr;
    return (jobject)exception;
}

/// Throws an exception. This function does not return.
void throwException(jcontext ctx, jobject exception) {
    ctx->currentException = (jthrowable)exception;
    throw JavaException();
}

int findExceptionHandler(jcontext ctx, int location, const FrameInfo *info) {
    auto exception = (jobject)ctx->currentException;
    for (int i = 0; i < info->exceptionScopeCount; i++) {
        auto &scope = info->exceptionScopes[i];
        if (location < scope.startLocation || location >= scope.endLocation)
            continue;
        if (scope.type && !isInstance(ctx, exception, scope.type))
            continue;
        return i + 1;
    }
    return 0;
}

void throwDivisionByZero(jcontext ctx) {
    constructAndThrowMsg<&class_java_lang_ArithmeticException, init_java_lang_ArithmeticException_java_lang_String>(ctx, "/ by zero");
}

void throwClassCast(jcontext ctx) {
    constructAndThrow<&class_java_lang_ClassCastException, init_java_lang_ClassCastException>(ctx);
}

void throwNullPointer(jcontext ctx) {
    constructAndThrow<&class_java_lang_NullPointerException, init_java_lang_NullPointerException>(ctx);
}

void throwStackOverflow(jcontext ctx) {
    constructAndThrow<&class_java_lang_StackOverflowError, init_java_lang_StackOverflowError>(ctx);
}

void throwIndexOutOfBounds(jcontext ctx) {
    constructAndThrow<&class_java_lang_IndexOutOfBoundsException, init_java_lang_IndexOutOfBoundsException>(ctx);
}

void throwIllegalArgument(jcontext ctx) {
    constructAndThrow<&class_java_lang_IllegalArgumentException, init_java_lang_IllegalArgumentException>(ctx);
}

void throwNoSuchMethod(jcontext ctx) {
    constructAndThrow<&class_java_lang_NoSuchMethodError, init_java_lang_NoSuchMethodError>(ctx);
}

void throwIOException(jcontext ctx, const char *message) {
    if (message)
        constructAndThrowMsg<&class_java_io_IOException, init_java_io_IOException_java_lang_String>(ctx, message);
    constructAndThrow<&class_java_io_IOException, init_java_io_IOException>(ctx);
}

void throwRuntimeException(jcontext ctx, const char *message) {
    if (message)
        constructAndThrowMsg<&class_java_lang_RuntimeException, init_java_lang_RuntimeException_java_lang_String>(ctx, message);
    constructAndThrow<&class_java_lang_RuntimeException, init_java_lang_RuntimeException>(ctx);
}

/// Lock on a monitor. Throws exceptions.
void monitorEnter(jcontext ctx, jobject object) {
    NULL_CHECK(object);
    auto monitor = monitorOf(object);
    if (!monitor->lock.try_lock()) {
        // Waiting must not hold up the collector
        ctx->blockedBy = object;
        enterBlocked(ctx);
        monitor->lock.lock();
        leaveBlocked(ctx);
        ctx->blockedBy = nullptr;
    }
    monitor->owner = ctx;
    ++monitor->depth;
}

/// Unlock on a monitor. Throws exceptions.
void monitorExit(jcontext ctx, jobject object) {
    NULL_CHECK(object);
    auto monitor = monitorOf(object);
    monitorOwnerCheck(ctx, object);
    if (--monitor->depth == 0)
        monitor->owner = nullptr;
    monitor->lock.unlock();
}

/// Checks if the current thread owns a given monitor. Throws exceptions.
void monitorOwnerCheck(jcontext ctx, jobject object) {
    if (monitorOf(object)->owner != ctx) CPP_UNLIKELY
        constructAndThrow<&class_java_lang_IllegalMonitorStateException, init_java_lang_IllegalMonitorStateException>(ctx);
}

/// Checks if the current thread is interrupted. Throws exceptions.
void interruptedCheck(jcontext ctx) {
    if (ctx->thread->F_interrupted) CPP_UNLIKELY {
        ctx->thread->F_interrupted = false;
        constructAndThrow<&class_java_lang_InterruptedException, init_java_lang_InterruptedException>(ctx);
    }
}

jobject boxByte(jcontext ctx, jbyte value) {
    return SM_java_lang_Byte_valueOf_byte_R_java_lang_Byte(ctx, value);
}

jobject boxCharacter(jcontext ctx, jchar value) {
    return SM_java_lang_Character_valueOf_char_R_java_lang_Character(ctx, value);
}

jobject boxShort(jcontext ctx, jshort value) {
    return SM_java_lang_Short_valueOf_short_R_java_lang_Short(ctx, value);
}

jobject boxInteger(jcontext ctx, jint value) {
    return SM_java_lang_Integer_valueOf_int_R_java_lang_Integer(ctx, value);
}

jobject boxLong(jcontext ctx, jlong value) {
    return SM_java_lang_Long_valueOf_long_R_java_lang_Long(ctx, value);
}

jobject boxFloat(jcontext ctx, jfloat value) {
    return SM_java_lang_Float_valueOf_float_R_java_lang_Float(ctx, value);
}

jobject boxDouble(jcontext ctx, jdouble value) {
    return SM_java_lang_Double_valueOf_double_R_java_lang_Double(ctx, value);
}

jobject boxBoolean(jcontext ctx, jbool value) {
    return SM_java_lang_Boolean_valueOf_boolean_R_java_lang_Boolean(ctx, value);
}

jbyte unboxByte(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz != (intptr_t) &class_java_lang_Byte) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Byte *) boxed)->F_value;
}

jchar unboxCharacter(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz != (intptr_t) &class_java_lang_Character) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Character *) boxed)->F_value;
}

jshort unboxShort(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz == (intptr_t) &class_java_lang_Byte)
        return unboxByte(ctx, boxed);
    if (boxed->clazz != (intptr_t) &class_java_lang_Short) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Short *) boxed)->F_value;
}

jint unboxInteger(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz == (intptr_t) &class_java_lang_Byte)
        return unboxByte(ctx, boxed);
    if (boxed->clazz == (intptr_t) &class_java_lang_Short)
        return unboxShort(ctx, boxed);
    if (boxed->clazz != (intptr_t) &class_java_lang_Integer) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Integer *) boxed)->F_value;
}

jlong unboxLong(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz == (intptr_t) &class_java_lang_Byte)
        return unboxByte(ctx, boxed);
    if (boxed->clazz == (intptr_t) &class_java_lang_Short)
        return unboxShort(ctx, boxed);
    if (boxed->clazz == (intptr_t) &class_java_lang_Integer)
        return unboxInteger(ctx, boxed);
    if (boxed->clazz != (intptr_t) &class_java_lang_Long) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Long *) boxed)->F_value;
}

jfloat unboxFloat(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz == (intptr_t) &class_java_lang_Byte)
        return unboxByte(ctx, boxed);
    if (boxed->clazz == (intptr_t) &class_java_lang_Short)
        return unboxShort(ctx, boxed);
    if (boxed->clazz == (intptr_t) &class_java_lang_Integer)
        return (jfloat)unboxInteger(ctx, boxed);
    if (boxed->clazz != (intptr_t) &class_java_lang_Float) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Float *) boxed)->F_value;
}

jdouble unboxDouble(jcontext ctx, jobject boxed) {
    if (isInstance(ctx, boxed, &class_java_lang_Number))
        return invokeVirtual<func_java_lang_Number_doubleValue_R_double, VTABLE_java_lang_Number_doubleValue_R_double>(ctx, boxed);
    if (NULL_CHECK(boxed)->clazz != (intptr_t) &class_java_lang_Double) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Double *) boxed)->F_value;
}

jbool unboxBoolean(jcontext ctx, jobject boxed) {
    if (NULL_CHECK(boxed)->clazz != (intptr_t) &class_java_lang_Boolean) CPP_UNLIKELY
        throwIllegalArgument(ctx);
    return ((java_lang_Boolean *) boxed)->F_value;
}

}
