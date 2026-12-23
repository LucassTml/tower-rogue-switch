#pragma once
#include "Clearwing.h"
#include <atomic>
#include <string>

extern int appArgc;
extern char **appArgv;

extern int exitCode;

/// Writes a line to the log at once, so that it is on the SD card whatever happens next.
void note(const char *format, ...) __attribute__((format(printf, 1, 2)));

extern "C" bool isExiting();
extern "C" bool joinThreads();

/// The same for text that can wait: another thread writes it soon, so that the SD card holds nobody up.
void noteLater(const std::string &text);

/// Notes what all threads are doing if no picture has been shown for a while.
void watchStart();
extern std::atomic_int picturesShown;
extern "C" int describeThreads(char *out, int size);

/// Marks a stretch in which this thread only waits, so that a collection need not wait for it. No objects may be touched inside.
struct Waiting {
    jcontext ctx;
    explicit Waiting(jcontext ctx) : ctx(ctx) { enterBlocked(ctx); }
    ~Waiting() { leaveBlocked(ctx); }
};
