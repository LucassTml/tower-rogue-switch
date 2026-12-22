#include "io/github/lucasstml/towerrogue/Main.h"
#include "platform.h"
#include <cstring>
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

static void sample(int, siginfo_t *, void *c) {
    int i = __atomic_fetch_add(&sampleCount, 1, __ATOMIC_RELAXED);
    if (i < 200000) samples[i] = (uintptr_t) ((ucontext_t *) c)->uc_mcontext.gregs[REG_RIP] - (uintptr_t) &__executable_start;
}

static void profile() {
    struct sigaction a{};
    a.sa_sigaction = sample;
    a.sa_flags = SA_SIGINFO | SA_RESTART;
    sigaction(SIGPROF, &a, nullptr);
    itimerval t{ { 0, 1000 }, { 0, 1000 } };
    setitimer(ITIMER_PROF, &t, nullptr);
    atexit([] {
        itimerval off{};
        setitimer(ITIMER_PROF, &off, nullptr);
        FILE *f = fopen(getenv("PROF"), "w");
        for (int i = 0; i < std::min(sampleCount, 200000); i++) fprintf(f, "%lx\n", samples[i]);
        fclose(f);
    });
}
#endif

int main(int argc, char **argv) {
    appArgc = argc;
    appArgv = argv;
#ifndef __SWITCH__
    prctl(PR_SET_PTRACER, PR_SET_PTRACER_ANY, 0, 0, 0); // So that a debugger may look at a stuck test
    if (getenv("PROF")) profile();
    for (int i = 1; i < argc; i++)
        if (strncmp(argv[i], "-D", 2)) programArguments.push_back(argv[i]);
#endif
#ifdef __SWITCH__
    romfsInit();
    mkdir("sdmc:/switch", 0777);
    mkdir("sdmc:/switch/TwiceCursed", 0777);
    // Messages and crash reports for whoever has to find out what went wrong
    freopen("sdmc:/switch/TwiceCursed/log.txt", "w", stderr);
    dup2(fileno(stderr), fileno(stdout));
    setvbuf(stderr, nullptr, _IOLBF, 1024);
    // Everything is drawn by the processor and the graphics chip only shows the result, so give the speed to the processor
    appletSetCpuBoostMode(ApmCpuBoostMode_FastLoad);
#endif
#ifdef __SWITCH__
    // The main thread's stack is too small for the collector and the deeper parts of the game
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 8 << 20);
    pthread_t game;
    pthread_create(&game, &attr, [](void *) -> void * {
        runVM(SM_io_github_lucasstml_towerrogue_Main_main_Array1_java_lang_String);
        return nullptr;
    }, nullptr);
    pthread_join(game, nullptr);
    fflush(nullptr);
    appletSetCpuBoostMode(ApmCpuBoostMode_Normal);
    // The loader unloads the program next, which no thread may still be running in
    if (!joinThreads()) svcExitProcess();
#else
    runVM(SM_io_github_lucasstml_towerrogue_Main_main_Array1_java_lang_String);
    joinThreads();
#endif
    return exitCode;
}
