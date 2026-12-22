// Two helpers for the game's thread: the console gives a game three processor cores.
#include "pool.h"

#include <atomic>
#include <condition_variable>
#include <mutex>
#include <thread>

#include <cstdlib>

static constexpr int HELPERS = 2;

static std::mutex lock;
static std::condition_variable work, done;
static const std::function<void(int)> *job;
static int jobSize, jobNumber, busy;
static bool ending;
static std::thread helpers[HELPERS];
static std::atomic_int nextPiece;

static void helper() {
    threadRole(Role::Helper);
    int seen = 0;
    std::unique_lock guard(lock);
    while (true) {
        work.wait(guard, [&] { return ending || (job && jobNumber != seen); });
        if (ending) return;
        seen = jobNumber;
        auto mine = job;
        int n = jobSize;
        busy++;
        guard.unlock();
        for (int i; (i = nextPiece++) < n;) (*mine)(i);
        guard.lock();
        if (--busy == 0) done.notify_one();
    }
}

void endHelpers() {
    {
        std::lock_guard guard(lock);
        ending = true;
    }
    work.notify_all();
    for (auto &h : helpers) if (h.joinable()) h.join();
}

void inParallel(int n, const std::function<void(int)> &piece) {
    static bool started, alone;
    static thread_local bool other;
    static std::thread::id owner;
    if (n < 2 || other) {
        for (int i = 0; i < n; i++) piece(i);
        return;
    }
    if (started && owner != std::this_thread::get_id()) {
        other = true;
        return inParallel(n, piece);
    }
    if (!started) {
        owner = std::this_thread::get_id();
        started = true;
#ifndef __SWITCH__
        alone = getenv("ONE_CORE") != nullptr;
#endif
        try {
            if (!alone) for (auto &h : helpers) h = std::thread(helper);
        } catch (...) {
            alone = true;
        }
    }
    if (alone) {
        for (int i = 0; i < n; i++) piece(i);
        return;
    }
    {
        std::lock_guard guard(lock);
        job = &piece;
        jobSize = n;
        jobNumber++;
        nextPiece = 0;
    }
    work.notify_all();
    for (int i; (i = nextPiece++) < n;) piece(i);
    // A helper that has not woken up by now finds no job left and is not waited for
    std::unique_lock guard(lock);
    job = nullptr;
    done.wait(guard, [] { return busy == 0; });
}
