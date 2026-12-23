#include "io/github/lucasstml/towerrogue/Main.h"
#include "platform.h"
#include "pool.h"
#include <cstring>
#include <exception>
#include <string>
#include <vector>

extern std::vector<std::string> programArguments;

#ifdef __SWITCH__
#include <switch.h>
#include <cstdio>
#include <pthread.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

#ifndef __SWITCH__
#include <csignal>
#include <sys/prctl.h>
#include <execinfo.h>
#include <sys/time.h>
#include <ucontext.h>
#include <cstdio>

// PROF=file: where the program spends its time, one address per sample
extern char __executable_start;
static uintptr_t samples[200000];
static int sampleCount;

// JPROF=file: the Java methods running at each sample, outermost first
static const char *stacks[60000][40];
static bool slowSample[60000];

/// JSLOW=ms: only the samples taken during pictures that needed longer than that.
void pictureDone(double ms) {
    static int from;
    static const double limit = getenv("JSLOW") ? atof(getenv("JSLOW")) : -1;
    int to = std::min(sampleCount, 60000);
    if (ms > limit) for (int i = from; i < to; i++) slowSample[i] = true;
    from = to;
}

static void sampleJava(int, siginfo_t *, void *) {
    auto ctx = getThreadContext();
    if (!ctx) return;
    int i = __atomic_fetch_add(&sampleCount, 1, __ATOMIC_RELAXED), n = std::min(ctx->stackDepth, 39);
    if (i < 60000) for (int k = 0; k < n; k++) stacks[i][k] = ctx->frames[k].info ? ctx->frames[k].info->method : nullptr;
}

static void sample(int, siginfo_t *, void *c) {
    int i = __atomic_fetch_add(&sampleCount, 1, __ATOMIC_RELAXED);
    if (i < 200000) samples[i] = (uintptr_t) ((ucontext_t *) c)->uc_mcontext.gregs[REG_RIP] - (uintptr_t) &__executable_start;
}

static void profile() {
    struct sigaction a{};
    a.sa_sigaction = getenv("JPROF") ? sampleJava : sample;
    a.sa_flags = SA_SIGINFO | SA_RESTART;
    sigaction(SIGPROF, &a, nullptr);
    itimerval t{ { 0, 1000 }, { 0, 1000 } };
    setitimer(ITIMER_PROF, &t, nullptr);
    atexit([] {
        itimerval off{};
        setitimer(ITIMER_PROF, &off, nullptr);
        if (auto name = getenv("JPROF")) {
            FILE *j = fopen(name, "w");
            for (int i = 0; i < std::min(sampleCount, 60000); i++) {
                if (getenv("JSLOW") && !slowSample[i]) continue;
                for (auto m : stacks[i]) if (m) fprintf(j, "%s;", m);
                fputc('\n', j);
            }
            fclose(j);
            return;
        }
        FILE *f = fopen(getenv("PROF"), "w");
        for (int i = 0; i < std::min(sampleCount, 200000); i++) fprintf(f, "%lx\n", samples[i]);
        fclose(f);
    });
}
#endif

extern "C" void keepReserve();

int main(int argc, char **argv) {
    appArgc = argc;
    appArgv = argv;
    keepReserve();
#ifndef __SWITCH__
    prctl(PR_SET_PTRACER, PR_SET_PTRACER_ANY, 0, 0, 0); // So that a debugger may look at a stuck test
    if (getenv("PROF") || getenv("JPROF")) profile();
    for (int i = 1; i < argc; i++)
        if (strncmp(argv[i], "-D", 2)) programArguments.push_back(argv[i]);
#endif
#ifdef __SWITCH__
    Result resources = romfsInit();
    mkdir("sdmc:/switch", 0777);
    mkdir("sdmc:/switch/TwiceCursed", 0777);
    // Messages and crash reports for whoever has to find out what went wrong
    // The logs of the last starts stay: after a crash the next start would erase the one that matters
    auto old = [](int i) { return "sdmc:/switch/TwiceCursed/log" + (i ? "-" + std::to_string(i) : std::string()) + ".txt"; };
    unlink(old(4).c_str());
    for (int i = 3; i >= 0; i--) rename(old(i).c_str(), old(i + 1).c_str());
    freopen("sdmc:/switch/TwiceCursed/log.txt", "w", stderr);
    dup2(fileno(stderr), fileno(stdout));
    setvbuf(stderr, nullptr, _IOLBF, 1024);
    setvbuf(stdout, nullptr, _IOLBF, 1024);
    std::set_terminate([] {
        try {
            if (auto e = std::current_exception()) std::rethrow_exception(e);
            note("ended: no reason given");
        } catch (const std::exception &e) {
            note("ended: %s", e.what());
        } catch (...) {
            note("ended: unknown exception");
        }
        static char text[6000];
        describeThreads(text, sizeof(text));
        note("%s", text);
        abort();
    });
    u64 total = 0, used = 0;
    svcGetInfo(&total, InfoType_TotalMemorySize, CUR_PROCESS_HANDLE, 0);
    svcGetInfo(&used, InfoType_UsedMemorySize, CUR_PROCESS_HANDLE, 0);
    u32 system = hosversionGet();
    note("Twice Cursed, built " __DATE__ " " __TIME__ ", system %u.%u.%u, applet type %d, memory %lu of %lu MB, resources %x", HOSVER_MAJOR(system), HOSVER_MINOR(system), HOSVER_MICRO(system),
            (int) appletGetAppletType(), used >> 20, total >> 20, resources);
    // Everything is drawn by the processor and the graphics chip only shows the result, so give the speed to the processor
    appletSetCpuBoostMode(ApmCpuBoostMode_FastLoad);
#endif
#ifdef __SWITCH__
    // The main thread's stack is too small for the collector and the deeper parts of the game
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8 << 20);
    pthread_t game;
    int failed = pthread_create(&game, &attr, [](void *) -> void * {
        note("game thread");
        runVM(SM_io_github_lucasstml_towerrogue_Main_main_Array1_java_lang_String);
        return nullptr;
    }, nullptr);
    if (failed) {
        note("no game thread: %d", failed);
        return 1;
    }
    pthread_join(game, nullptr);
    note("game over, code %d", exitCode);
    fflush(nullptr);
    appletSetCpuBoostMode(ApmCpuBoostMode_Normal);
    // Not back to the loader: it would start another program on top of what this one leaves behind (network, threads),
    // and that ended in a black screen and a crash of the console. This way the system cleans up everything.
    svcExitProcess();
#else
    runVM(SM_io_github_lucasstml_towerrogue_Main_main_Array1_java_lang_String);
    endHelpers();
    joinThreads();
#endif
    return exitCode;
}
