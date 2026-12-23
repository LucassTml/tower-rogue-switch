// Files, clocks, numbers and settings of the machine the game runs on.
#include "java/io/File.h"
#include "java/lang/String.h"
#include "java/lang/System.h"
#include "java/lang/Runtime.h"
#include "java/nio/file/Files.h"
#include "java/time/LocalDateTime.h"
#include "java/util/Numbers.h"
#include "platform.h"
#include "pool.h"

#include <cstdarg>
#include <mutex>
#include <algorithm>
#include <charconv>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <string>
#include <vector>
#include <atomic>
#include <sys/stat.h>
#include <unistd.h>

#ifdef __SWITCH__
#include <switch.h>
#endif

#ifndef __SWITCH__
extern int64_t scriptClock;
#endif
#ifdef __SWITCH__
static const u64 startTick = armGetSystemTick();

// ---- crashes: where the program was goes to the log. switch/scripts/where.sh turns the numbers into names.

extern "C" {

alignas(16) u8 __nx_exception_stack[0x10000];
u64 __nx_exception_stack_size = sizeof(__nx_exception_stack);

/// Its own file and no stdio: the crash may have happened inside of it.
static void writeCrash(const char *s, int n) {
    FsFileSystem *sd = fsdevGetDeviceFileSystem("sdmc");
    FsFile f;
    const char *path = "/switch/TwiceCursed/crash.txt";
    if (sd) {
        fsFsDeleteFile(sd, path);
        if (R_SUCCEEDED(fsFsCreateFile(sd, path, n, 0)) && R_SUCCEEDED(fsFsOpenFile(sd, path, FsOpenMode_Write, &f))) {
            fsFileWrite(&f, 0, s, n, FsWriteOption_Flush);
            fsFileClose(&f);
            fsFsCommit(sd);
        }
    }
}

/// The console's library ends the program with this when something it needs fails, without a word.
void NORETURN __real_diagAbortWithResult(Result r);
void NORETURN __wrap_diagAbortWithResult(Result r) {
    static char text[6000];
    describeThreads(text, sizeof(text));
    note("the system library gave up: %x\n%s", r, text);
    __real_diagAbortWithResult(r);
}

void __libnx_exception_handler(ThreadExceptionDump *d) {
    MemoryInfo code{};
    u32 ignored;
    svcQueryMemory(&code, &ignored, (u64) &__libnx_exception_handler);
    auto base = code.addr; // The code is mapped in one piece and starts at 0 in the file
    auto off = [&](u64 a) { return a - base; };
    char s[1536];
    int n = snprintf(s, sizeof(s), "CRASH type %x esr %x address %lx pc +%lx lr +%lx sp %lx base %lx\ncalls:", d->error_desc, d->esr, d->far.x, off(d->pc.x), off(d->lr.x), d->sp.x, base);
    for (u64 fp = d->fp.x, i = 0; i < 24 && fp && !(fp & 7); i++) {
        MemoryInfo info;
        u32 page;
        if (R_FAILED(svcQueryMemory(&info, &page, fp)) || !(info.perm & Perm_R) || fp + 16 > info.addr + info.size) break;
        n += snprintf(s + n, sizeof(s) - n, " +%lx", off(((u64 *) fp)[1]));
        if (((u64 *) fp)[0] <= fp) break;
        fp = ((u64 *) fp)[0];
    }
    n += snprintf(s + n, sizeof(s) - n, "\nregisters:");
    for (int i = 0; i < 29; i++) n += snprintf(s + n, sizeof(s) - n, " %lx", d->cpu_gprs[i].x);
    writeCrash(s, n);
    // Again with the Java methods: looking at them may fail as well, and then the first report stays
    static char all[8192];
    n = snprintf(all, sizeof(all), "%s\n", s);
    n += describeThreads(all + n, (int) sizeof(all) - n);
    writeCrash(all, n);
    svcReturnFromException(MAKERESULT(Module_Libnx, LibnxError_ShouldNotHappen));
}

}
#endif

int appArgc;
char **appArgv;
std::vector<std::string> programArguments; // Without -D settings

static std::string text(jcontext ctx, jobject s) {
    return stringToNative(ctx, (jstring) NULL_CHECK(s));
}

#ifdef __SWITCH__
static const std::string home = "sdmc:/switch/TwiceCursed", resources = "romfs:";

/// Threads get 128 KB of stack here unless they ask; the converted code needs more.
extern "C" int __real___syscall_thread_create(struct __pthread_t **thread, void *(*func)(void *), void *arg, void *stack, size_t size);
extern "C" int __wrap___syscall_thread_create(struct __pthread_t **thread, void *(*func)(void *), void *arg, void *stack, size_t size) {
    return __real___syscall_thread_create(thread, func, arg, stack, stack ? size : std::max(size, (size_t) 2 << 20));
}

/// New threads all start with the lowest priority on the first core. A lower number goes first; the game has cores 0 to 2.
void threadRole(Role role) {
    static std::atomic_int helpers;
    static const struct { int priority, core; } ROLES[] = { { 0x2B, 1 }, { 0x2C, 0 }, { 0x2D, 0 }, { 0x2E, 2 }, { 0x3B, 2 }, { 0x2C, 2 } };
    auto r = ROLES[(int) role];
    if (role == Role::Helper) r.core = 1 + helpers++ % 2;
    svcSetThreadPriority(CUR_THREAD_HANDLE, r.priority);
    u64 mask = 0;
    if (R_SUCCEEDED(svcGetInfo(&mask, InfoType_CoreMask, CUR_PROCESS_HANDLE, 0)) && (mask >> r.core & 1))
        svcSetThreadCoreMask(CUR_THREAD_HANDLE, r.core, (u32) mask & 7);
}
#else
static const std::string home = getenv("APP_HOME") ? getenv("APP_HOME") : "app-home", resources = getenv("APP_RES") ? getenv("APP_RES") : "res";

void threadRole(Role) {
}
#endif

void platformThreadStart(const char *name) {
    std::string_view n = name ? name : "";
    threadRole(n == "Main" ? Role::Game : n == "audio" ? Role::Sound : n == "GC" ? Role::Collector : Role::Background);
}

void note(const char *format, ...) {
#ifdef __SWITCH__
    static std::mutex lock;
    std::lock_guard guard(lock);
    va_list args;
    va_start(args, format);
    fprintf(stderr, "[%6u ms] ", (unsigned) (armTicksToNs(armGetSystemTick() - startTick) / 1000000));
    vfprintf(stderr, format, args);
    va_end(args);
    fputc('\n', stderr);
    fflush(stdout);
    fflush(stderr);
    fsync(fileno(stderr));
#else
    if (!getenv("NOTES")) return;
    va_list args;
    va_start(args, format);
    vfprintf(stderr, format, args);
    va_end(args);
    fputc('\n', stderr);
#endif
}

void atomicFlush(FILE *f) {
    fflush(f);
    fsync(fileno(f));
}

extern "C" {

const char *getOSLanguage() {
#ifdef __SWITCH__
    static char name[16];
    u64 code = 0;
    if (R_SUCCEEDED(setInitialize())) {
        setGetSystemLanguage(&code);
        setExit();
    }
    memcpy(name, &code, 8);
    return name[0] ? name : "en-US";
#else
    return "en-US";
#endif
}

jobject SM_java_lang_System_platformProperty_java_lang_String_R_java_lang_String(jcontext ctx, jobject keyObj) {
    auto key = text(ctx, keyObj);
    std::string value;
    if (key == "user.home") value = home;
    else if (key == "towerrogue.home") value = home + "/saves";
    else if (key == "java.io.tmpdir") value = home + "/tmp";
    else if (key == "os.name") value = "Nintendo Switch";
    else if (key == "os.arch") value = "aarch64";
    else if (key == "file.separator") value = "/";
    else if (key == "path.separator") value = ":";
    else if (key == "line.separator") value = "\n";
    else if (key == "app.program") {
        std::string own = appArgc > 0 ? appArgv[0] : "";
        if (own.size() > 4 && own.ends_with(".nro")) value = own;
    }
#ifndef __SWITCH__
    // Test builds take Java's -Dname=value
    for (int i = 1; i < appArgc; i++) {
        std::string a = appArgv[i];
        if (a.starts_with("-D" + key + "=")) value = a.substr(key.size() + 3);
    }
#endif
    return value.empty() ? nullptr : (jobject) stringFromNative(ctx, value.c_str());
}

jlong SM_java_lang_System_nanoTime_R_long(jcontext ctx) {
#ifndef __SWITCH__
    if (scriptClock) return scriptClock;
#endif
    return std::chrono::duration_cast<std::chrono::nanoseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

void SM_java_time_LocalDateTime_clock_Array1_int(jcontext ctx, jobject out) {
    auto now = std::chrono::system_clock::now();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count();
    time_t seconds = ms / 1000;
    tm t{};
    localtime_r(&seconds, &t);
    int v[] = { t.tm_year + 1900, t.tm_mon + 1, t.tm_mday, t.tm_hour, t.tm_min, t.tm_sec, (int) (ms % 1000) };
    memcpy(((jarray) NULL_CHECK(out))->data, v, sizeof(v));
}

/// The shortest digits that give the same number back: "digits" + "e" + exponent of 0.digits.
jobject SM_java_util_Numbers_digits_double_R_java_lang_String(jcontext ctx, jdouble v) {
    char s[40];
    auto end = std::to_chars(s, s + sizeof(s), v, std::chars_format::scientific).ptr;
    std::string all(s, end), digits;
    auto e = all.find('e');
    for (char c : all.substr(0, e)) if (c != '.' && c != '-') digits += c;
    return (jobject) stringFromNative(ctx, (digits + "e" + std::to_string(std::stoi(all.substr(e + 1)) + 1)).c_str());
}

jdouble SM_java_util_Numbers_parseImpl_java_lang_String_R_double(jcontext ctx, jobject s) {
    auto t = text(ctx, s);
    char *end;
    double v = strtod(t.c_str(), &end);
    return t.empty() || *end ? NAN : v;
}

// ---- files

/// A path as the console takes it: "romfs://data" is an error there, not another way to write "romfs:/data".
static std::string pathOf(jcontext ctx, jobject s) {
    std::string out;
    for (char c : text(ctx, s)) if (c != '/' || !out.ends_with('/')) out += c;
    return out;
}

extern "C++" std::string resourcePath(jcontext ctx, jobject name) {
    return resources + pathOf(ctx, name);
}

jobject SM_java_nio_file_Files_resourceRoot_R_java_lang_String(jcontext ctx) {
    return (jobject) stringFromNative(ctx, (resources + "/").c_str());
}

jint SM_java_nio_file_Files_kind_java_lang_String_R_int(jcontext ctx, jobject path) {
    struct stat s{};
    auto name = pathOf(ctx, path);
    if (stat(name.c_str(), &s)) {
#ifdef __SWITCH__
        // The console lost power between the two steps of a rename
        if (rename((name + ".keep").c_str(), name.c_str()) || stat(name.c_str(), &s))
#endif
        return 0;
    }
    return S_ISDIR(s.st_mode) ? 2 : 1;
}

jobject SM_java_nio_file_Files_load_java_lang_String_R_Array1_byte(jcontext ctx, jobject path) {
    auto name = pathOf(ctx, path);
    struct stat s{};
    if (stat(name.c_str(), &s) || S_ISDIR(s.st_mode)) return nullptr;
    FILE *f = fopen(name.c_str(), "rb");
    if (!f) return nullptr;
    auto out = createArray(ctx, &class_byte, (int) s.st_size);
    bool good = fread(out->data, 1, out->length, f) == (size_t) out->length;
    fclose(f);
    return good ? (jobject) out : nullptr;
}

jbool SM_java_nio_file_Files_store_java_lang_String_Array1_byte_R_boolean(jcontext ctx, jobject path, jobject data) {
    auto bytes = (jarray) NULL_CHECK(data);
    FILE *f = fopen(pathOf(ctx, path).c_str(), "wb");
    if (!f) return false;
    bool good = fwrite(bytes->data, 1, bytes->length, f) == (size_t) bytes->length;
    atomicFlush(f);
    return !fclose(f) && good;
}

jbool SM_java_nio_file_Files_mkdir_java_lang_String_R_boolean(jcontext ctx, jobject path) {
    return !mkdir(pathOf(ctx, path).c_str(), 0777);
}

jbool SM_java_nio_file_Files_remove_java_lang_String_R_boolean(jcontext ctx, jobject path) {
    auto name = pathOf(ctx, path);
    struct stat s{};
    if (stat(name.c_str(), &s)) return false;
    return !(S_ISDIR(s.st_mode) ? rmdir(name.c_str()) : unlink(name.c_str()));
}

jbool SM_java_nio_file_Files_rename_java_lang_String_java_lang_String_R_boolean(jcontext ctx, jobject from, jobject to) {
    auto a = pathOf(ctx, from), b = pathOf(ctx, to);
#ifdef __SWITCH__
    // The SD card's file system cannot rename over a file, so the old one steps aside first
    struct stat s{};
    if (stat(a.c_str(), &s)) return false;
    auto old = b + ".keep";
    bool there = !stat(b.c_str(), &s);
    if (there) {
        unlink(old.c_str());
        if (rename(b.c_str(), old.c_str())) return false;
    }
    if (rename(a.c_str(), b.c_str())) {
        if (there) rename(old.c_str(), b.c_str());
        return false;
    }
    if (there) unlink(old.c_str());
    fsdevCommitDevice("sdmc");
    return true;
#else
    return !rename(a.c_str(), b.c_str());
#endif
}

jlong SM_java_lang_Runtime_totalMemoryImpl_R_long(jcontext ctx) {
    return getHeapUsage() + (int64_t(64) << 20);
}

jlong SM_java_lang_Runtime_freeMemoryImpl_R_long(jcontext ctx) {
    return int64_t(64) << 20;
}

jlong SM_java_lang_Runtime_maxMemoryImpl_R_long(jcontext ctx) {
    return int64_t(1) << 31;
}

}

/// Bytes the game may use up between two memory clean-ups, by what the console grants: 3 GB and more when started from
/// the home screen, far less inside an applet.
extern "C" int64_t memoryBetweenCollections() {
#ifdef __SWITCH__
    u64 total = 0;
    svcGetInfo(&total, InfoType_TotalMemorySize, CUR_PROCESS_HANDLE, 0);
    return total > (u64(2500) << 20) ? int64_t(700) << 20 : total > (u64(1200) << 20) ? int64_t(320) << 20 : int64_t(128) << 20;
#else
    return 0;
#endif
}
