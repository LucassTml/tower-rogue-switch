// The heap: small objects live in 64 KB blocks of equal slots, larger ones on their own. A collection stops all
// threads only to mark; dead slots are taken back afterwards, block by block, when a thread needs memory of that
// size or by the collector's thread in the background.

// Bytes handed out between collections. Each one is a visible hitch on the console, which has 3 GB to spare, so they
// are rare there, and mostly happen when a new screen opens (tidy).
#ifdef __SWITCH__
int64_t memoryBetweenCollections(); // platform.cpp
static const int64_t GC_TRIGGER = memoryBetweenCollections(), GC_TIDY = std::min(GC_TRIGGER / 2, int64_t(300) << 20);
#else
static const int64_t GC_TRIGGER = int64_t(getenv("GC_MB") ? atoi(getenv("GC_MB")) : 256) << 20, GC_TIDY = int64_t(96) << 20;
#endif

static constexpr size_t BLOCK = 1 << 16, UNIT = 16, SMALL = 512, KINDS = SMALL / UNIT + 1;

struct Block {
    int kind; // Slot size in units; the slots start at the second cache line
    int count;
    char *slot(int i) { return (char *) this + 64 + (size_t) i * kind * UNIT; }
};

// For test builds with -fsanitize=address: any use of what an object held after it was collected is reported
#ifdef __SANITIZE_ADDRESS__
#include <sanitizer/asan_interface.h>
#define FORBID(object, size) if ((size) > sizeof(java_lang_Object)) __asan_poison_memory_region((char *) (object) + sizeof(java_lang_Object), (size) - sizeof(java_lang_Object))
#define ALLOW(object, size) __asan_unpoison_memory_region((void *) (object), size)
#define UNCHECKED __attribute__((no_sanitize_address))
#else
#define FORBID(object, size)
#define ALLOW(object, size)
#define UNCHECKED
#endif

struct Pool {
    std::mutex lock;
    std::vector<Block *> blocks;
    size_t next{}; // Blocks from here on have not been swept since the last collection
};

struct Large {
    jobject object;
    int64_t size;
};

static Pool pools[KINDS];
static std::mutex largeLock;
static std::vector<Large> largeObjects;
static std::unordered_set<uintptr_t> *blockSet; // Written under blockLock, read while everything is stopped
static std::mutex blockLock;
static std::vector<jobject> largeSorted; // Filled for each collection. Always has room for all, because a collection may come when memory is full
static std::atomic_int64_t handedOut, heapUsage;
static std::mutex finalizeLock;
static std::vector<jobject> finalizable, finalizeQueue; // Objects with a Java finalizer; those waiting for it are kept alive
static std::vector<jweak> weaks;
static std::vector<jobject> deepMarkedObjects;
static jint currentMark;
static bool sweepingLarge;
extern int collections;
static void sweepLarge();

/// Whether an object left from before the last collection can go. Negative marks are kept objects.
static bool isDead(jobject object) {
    return object->gcMark >= GC_MARK_START && object->gcMark != currentMark;
}

static void release(jobject object) {
    if (object->monitor) delete (jmonitor) object->monitor;
    if (object->clazz == (intptr_t) &class_java_lang_String) delete[] (char *) ((jstring) object)->F_nativeString;
}

/// Chains the free slots of a block. Returns the bytes gained.
static int64_t sweepBlock(Block *block, void *&list) {
    int64_t size = block->kind * UNIT, gained = 0;
    for (int i = block->count - 1; i >= 0; i--) {
        auto object = (jobject) block->slot(i);
        if (object->clazz) {
            if (!isDead(object)) continue;
            release(object);
            object->clazz = 0;
        }
        object->vtable = (intptr_t) list;
        FORBID(object, (size_t) size);
        list = object;
        gained += size;
    }
    return gained;
}

/// Memory for a block, zeroed, or null. Blocks are cut from pieces of 4 MB: asked for one by one, each would cost twice
/// its size, because the allocator cannot put two of them next to each other. That once used up the console's memory.
static Block *newBlock() {
    static std::mutex lock;
    static char *piece;
    static size_t left;
    std::lock_guard guard(lock);
    if (left == 0) {
        for (left = 64; left > 0; left /= 4) if ((piece = (char *) aligned_alloc(BLOCK, left * BLOCK))) break;
        if (left == 0) return nullptr;
    }
    left--;
    auto block = piece;
    piece += BLOCK;
    memset(block, 0, BLOCK);
    return (Block *) block;
}

/// False if there is no memory left.
static bool refill(jcontext ctx, size_t kind) {
    auto &pool = pools[kind];
    void *list = nullptr;
    std::lock_guard guard(pool.lock);
    while (pool.next < pool.blocks.size()) {
        auto gained = sweepBlock(pool.blocks[pool.next++], list);
        // Nearly full blocks are not worth stopping for, so several are joined
        handedOut += gained;
        if (gained >= (int64_t) BLOCK / 8) break;
    }
    if (!list) {
        auto block = newBlock();
        if (!block) return false;
        block->kind = (int) kind;
        block->count = (int) ((BLOCK - 64) / (kind * UNIT));
        handedOut += sweepBlock(block, list);
        heapUsage += BLOCK;
        pool.blocks.push_back(block);
        pool.next++;
        std::lock_guard blockGuard(blockLock);
        if (!blockSet) blockSet = new std::unordered_set<uintptr_t>;
        blockSet->insert((uintptr_t) block / BLOCK);
    }
    ctx->freeSlots[kind] = list;
    return true;
}

extern "C++" void note(const char *format, ...);

static std::atomic<void *> reserve; // Given back when memory is full, so that the collection itself has some to work with

static bool freeReserve() {
    void *kept = reserve.exchange(nullptr);
    free(kept);
    return kept;
}

static void fillReserve() {
    if (!reserve) reserve = malloc(32 << 20);
}

/// The last way out when memory is full: collects and gives back at once.
static void makeRoom(jcontext ctx) {
    note("memory full: %ld MB in use", (long) (heapUsage >> 20));
    freeReserve();
    runGC(ctx);
    sweepLarge();
}

/// Lets the native parts survive full memory: frees the reserve and has the next allocation collect.
static void memoryFull() {
    if (!freeReserve()) throw std::bad_alloc();
    handedOut = GC_TRIGGER + 1;
}

void keepReserve() {
    fillReserve();
    std::set_new_handler(memoryFull);
}

static jobject gcAllocObject(jcontext ctx, jclass clazz, int64_t size, int mark) {
    if (handedOut.load(std::memory_order_relaxed) > GC_TRIGGER) CPP_UNLIKELY
        runGC(ctx);
    jobject object;
    size_t kind = (size + UNIT - 1) / UNIT;
    if (kind < KINDS) CPP_LIKELY {
        if (!ctx->freeSlots[kind] && !refill(ctx, kind)) CPP_UNLIKELY {
            makeRoom(ctx);
            if (!refill(ctx, kind)) constructAndThrow<&class_java_lang_OutOfMemoryError, init_java_lang_OutOfMemoryError>(ctx);
        }
        object = (jobject) ctx->freeSlots[kind];
        ctx->freeSlots[kind] = (void *) object->vtable;
        ALLOW(object, kind * UNIT);
        memset((void *) object, 0, kind * UNIT);
    } else {
        // Extra room so that vector code may read a little past the end
        object = (jobject) calloc(1, size + 32);
        if (!object) {
            makeRoom(ctx);
            object = (jobject) calloc(1, size + 32);
        }
        if (!object) constructAndThrow<&class_java_lang_OutOfMemoryError, init_java_lang_OutOfMemoryError>(ctx);
        handedOut += size;
        heapUsage += size;
        std::lock_guard guard(largeLock);
        largeObjects.push_back({ object, size });
        if (largeSorted.capacity() < largeObjects.size()) largeSorted.reserve(largeObjects.capacity());
    }
    object->vtable = (intptr_t) clazz->classVtable;
    // What is made while old slots are still being swept must not look dead
    object->gcMark = mark == GC_MARK_START ? currentMark : mark;
    object->clazz = (intptr_t) clazz;
    if (((void **) clazz->classVtable)[VTABLE_java_lang_Object_finalize] != (void *) M_java_lang_Object_finalize) CPP_UNLIKELY {
        if (clazz != &class_java_lang_String && clazz->arrayDimensions == 0) {
            std::lock_guard guard(finalizeLock);
            finalizable.push_back(object);
        }
    }
    return object;
}

/// Allocates an instance of a class. Caller must be at a safepoint, this calls the GC. Throws exceptions.
jobject gcAlloc(jcontext ctx, jclass clazz) {
    return gcAllocObject(ctx, clazz, clazz->size, GC_MARK_START);
}

jobject gcAllocArray(jcontext ctx, jclass clazz, int64_t bytes) {
    auto array = (jarray) gcAllocObject(ctx, clazz, (int64_t) sizeof(Array) + bytes, GC_MARK_START);
    array->data = array + 1;
    return (jobject) array;
}

/// Allocates an object that stays until it is unprotected. Prefer storing objects on a stack frame. Throws exceptions.
jobject gcAllocProtected(jcontext ctx, jclass clazz) {
    auto object = gcAllocObject(ctx, clazz, clazz->size, GC_MARK_PROTECTED);
    ctx->kept.push_back(object);
    return object;
}

static void addRoot(jobject object) {
    std::lock_guard guard(rootsLock);
    if (!rootObjects) rootObjects = new std::unordered_set<jobject>;
    rootObjects->insert(object);
}

jobject gcAllocEternal(jcontext ctx, jclass clazz) {
    auto object = gcAllocObject(ctx, clazz, clazz->size, GC_MARK_ETERNAL);
    addRoot(object);
    return object;
}

jobject makeEternal(jobject object) {
    object->gcMark = GC_MARK_ETERNAL;
    addRoot(object);
    return object;
}

jobject makeEphemeral(jobject object) {
    std::lock_guard guard(rootsLock);
    if (object->gcMark == GC_MARK_ETERNAL && rootObjects->erase(object)) object->gcMark = currentMark;
    return object;
}

/// Keeps an object on behalf of no thread in particular.
jobject protectObject(jobject object) {
    if (object->gcMark < GC_MARK_START) return object;
    object->gcMark = GC_MARK_PROTECTED;
    addRoot(object);
    return object;
}

jobject unprotectObject(jobject object) {
    if (object->gcMark != GC_MARK_PROTECTED) return object;
    object->gcMark = currentMark;
    auto &kept = threadContext->kept;
    for (size_t i = kept.size(); i-- > 0;) {
        if (kept[i] != object) continue;
        kept.erase(kept.begin() + (long) i);
        return object;
    }
    std::lock_guard guard(rootsLock);
    if (rootObjects) rootObjects->erase(object);
    return object;
}

void registerWeak(jweak reference) {
    std::lock_guard guard(finalizeLock);
    weaks.push_back(reference);
}

void deregisterWeak(jweak reference) {
    std::lock_guard guard(finalizeLock);
    std::erase(weaks, reference);
}

static void mark(jobject object, int depth) {
    if (object) ((gc_mark_ptr) ((jclass) object->clazz)->markFunction)(object, currentMark, depth);
}

static void markDeep() {
    while (!deepMarkedObjects.empty()) {
        auto deep = std::move(deepMarkedObjects);
        deepMarkedObjects.clear();
        for (auto object : deep) mark(object, 0);
    }
}

/// Whether a stack word is the address of a live object.
static bool isObject(jobject object) {
    auto address = (uintptr_t) object;
    if (address % UNIT || address < BLOCK) return false;
    if (blockSet && blockSet->contains(address / BLOCK)) {
        auto block = (Block *) (address / BLOCK * BLOCK);
        size_t offset = address % BLOCK, size = block->kind * UNIT;
        return offset >= 64 && (offset - 64) % size == 0 && (offset - 64) / size < (size_t) block->count && object->clazz;
    }
    return std::binary_search(largeSorted.begin(), largeSorted.end(), object);
}

/// Takes back what the last collection left. Everything must be done before marks change their meaning.
static void sweepLarge() {
    std::vector<Large> dead;
    {
        std::lock_guard guard(largeLock);
        if (!sweepingLarge) return;
        sweepingLarge = false;
        size_t kept = 0;
        for (auto &large : largeObjects)
            if (isDead(large.object)) dead.push_back(large);
            else largeObjects[kept++] = large;
        largeObjects.resize(kept);
    }
    for (auto &large : dead) {
        release(large.object);
        heapUsage -= large.size;
        free((void *) large.object);
    }
    if (collections > 0) fillReserve();
}

static void sweepAll() {
    sweepLarge();
    for (auto &pool : pools) {
        std::lock_guard guard(pool.lock);
        void *list;
        while (pool.next < pool.blocks.size()) {
            list = nullptr;
            sweepBlock(pool.blocks[pool.next++], list);
        }
    }
}

/// Runs finalizers and gives back large objects while the game goes on.
void collectionThreadFunc(jcontext ctx) {
    attachThread(ctx);
    platformThreadStart("GC");
    try {
        jtype frame[1]{};
        static constexpr FrameInfo frameInfo{ "GC:collect", 1 };
        FrameGuard frameRef{ ctx, &frameInfo, frame };
        while (true) {
            {
                std::lock_guard guard(finalizeLock);
                frame[0].o = nullptr;
                if (!finalizeQueue.empty()) {
                    frame[0].o = finalizeQueue.back();
                    finalizeQueue.pop_back();
                }
            }
            if (jobject object = frame[0].o) {
                tryCatch(ctx, [&] {
                    ((finalizer_ptr) ((void **) object->vtable)[VTABLE_java_lang_Object_finalize])(ctx, object);
                }, &class_java_lang_Throwable, [](jobject) {});
                SAFEPOINT();
                continue;
            }
            sweepLarge();
            SAFEPOINT();
            enterBlocked(ctx);
            std::this_thread::sleep_for(std::chrono::milliseconds(20));
            leaveBlocked(ctx);
            if (exiting) break;
        }
    } catch (const ExitException &) { }
    ctx->dead = true;
    enterBlocked(ctx);
}

float lastPause; // Of the latest collection, in milliseconds
int collections;

/// Runs the garbage collector
UNCHECKED void runGC(jcontext ctx) {
    static std::mutex collecting;
    if (!collecting.try_lock()) {
        // Another thread is at it: wait for it instead of allocating on
        enterBlocked(ctx);
        collecting.lock();
        collecting.unlock();
        leaveBlocked(ctx);
        return;
    }
    static constexpr FrameInfo frameInfo { "runGC", 0 };
    FrameGuard frameRef{ ctx, &frameInfo, nullptr };

    recordStack(ctx);
    auto began = std::chrono::steady_clock::now();
    __atomic_store_n(&suspendVM, true, __ATOMIC_SEQ_CST);
    while (true) {
        if (exiting) {
            collecting.unlock();
            throw ExitException();
        }
        bool blocked = false;
        acquireCriticalLock();
        for (auto other : threadContexts)
            if (other != ctx && !other->dead && !__atomic_load_n(&other->suspended, __ATOMIC_SEQ_CST)) blocked = true;
        releaseCriticalLock();
        if (!blocked) break;
        std::this_thread::sleep_for(std::chrono::microseconds(50));
    }
    auto stopped = std::chrono::steady_clock::now();

    acquireCriticalLock();
    sweepAll();
    if (++currentMark > GC_MARK_END) {
        // Old marks would be mistaken for new ones after starting over, so nothing may carry one
        currentMark = GC_MARK_START + 1;
        for (auto &pool : pools)
            for (auto block : pool.blocks)
                for (int i = 0; i < block->count; i++) {
                    auto object = (jobject) block->slot(i);
                    if (object->clazz && object->gcMark > GC_MARK_START) object->gcMark = GC_MARK_START;
                }
        for (auto &large : largeObjects)
            if (large.object->gcMark > GC_MARK_START) large.object->gcMark = GC_MARK_START;
    }
    largeSorted.clear();
    for (auto &entry : largeObjects) largeSorted.push_back(entry.object);
    std::sort(largeSorted.begin(), largeSorted.end());

    if (rootObjects)
        for (auto object : *rootObjects) mark(object, GC_DEPTH_ALWAYS);
    for (auto &pair : *classes) mark_java_lang_Class((jobject) pair.second, currentMark, GC_DEPTH_ALWAYS);
    for (auto &pair : *classes) ((gc_mark_ptr) pair.second->markFunction)(nullptr, currentMark, GC_DEPTH_ALWAYS);
    for (auto other : threadContexts) {
        mark((jobject) other->currentException, 0);
        for (auto object : other->globalRefs) mark(object, 0);
        for (auto object : other->kept) mark(object, GC_DEPTH_ALWAYS);
        for (int i = 0; i < other->stackDepth; i++) {
            const auto &frame = other->frames[i];
            for (int j = 0; j < frame.info->size; j++) {
                jobject object = frame.frame[j].o;
                if (isObject(object)) mark(object, 0);
            }
        }
        for (auto word : other->registers)
            if (isObject((jobject) word)) mark((jobject) word, 0);
        for (auto word = (uintptr_t *) ((uintptr_t) other->stackLow & ~(uintptr_t) 7); (char *) word < other->stackBase; word++)
            if (isObject((jobject) *word)) mark((jobject) *word, 0);
        memset(other->freeSlots, 0, sizeof(other->freeSlots));
    }
    for (auto object : finalizeQueue) mark(object, 0);
    markDeep();

    // Weak references first, so that nobody gets hold of an object being finalized
    std::erase_if(weaks, [](jweak weak) {
        if (isDead((jobject) weak)) return true;
        if (weak->F_ptr && isDead((jobject) weak->F_ptr)) weak->F_ptr = 0;
        return weak->F_ptr == 0;
    });
    size_t kept = 0, waiting = finalizeQueue.size();
    for (auto object : finalizable)
        if (isDead(object)) finalizeQueue.push_back(object);
        else finalizable[kept++] = object;
    finalizable.resize(kept);
    for (size_t i = waiting; i < finalizeQueue.size(); i++) mark(finalizeQueue[i], 0);
    markDeep();

    sweepingLarge = true;
    for (auto &pool : pools) pool.next = 0;
    handedOut = 0;
    releaseCriticalLock();
    __atomic_store_n(&suspendVM, false, __ATOMIC_SEQ_CST);
    lastPause = std::chrono::duration<float, std::milli>(std::chrono::steady_clock::now() - began).count();
    collections++;
    if (getenv("GC_LOG")) {
        auto ms = [](auto d) { return std::chrono::duration<double, std::milli>(d).count(); };
        fprintf(stderr, "gc: stop %.2f ms, mark %.2f ms, heap %.1f MB, %zu large\n", ms(stopped - began), ms(std::chrono::steady_clock::now() - stopped),
                (double) heapUsage / 1048576.0, largeObjects.size());
    }
    collecting.unlock();
}

void markDeepObject(jobject obj) {
    deepMarkedObjects.emplace_back(obj);
}

/// Collects early if there is enough to gain: for moments in which nobody notices.
void tidyHeap(jcontext ctx, bool visible) {
    // In the middle of a battle a pause shows, so there only when one would come during the next waves anyway
    if (handedOut.load(std::memory_order_relaxed) > (visible ? std::max(GC_TIDY, GC_TRIGGER / 5 * 3) : GC_TIDY)) runGC(ctx);
}

int64_t getHeapUsage() {
    return heapUsage;
}

/// Adjust the heap usage stat by the given amount. Does not throw exceptions.
void adjustHeapUsage(int64_t amount) {
    heapUsage += amount;
}
