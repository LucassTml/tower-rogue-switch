#pragma once
#include "Clearwing.h"

extern int appArgc;
extern char **appArgv;

extern int exitCode;
extern "C" bool isExiting();
extern "C" bool joinThreads();

/// Marks a stretch in which this thread only waits, so that a collection need not wait for it. No objects may be touched inside.
struct Waiting {
    jcontext ctx;
    explicit Waiting(jcontext ctx) : ctx(ctx) { enterBlocked(ctx); }
    ~Waiting() { leaveBlocked(ctx); }
};
