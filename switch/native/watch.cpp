// Keeps an eye on the game: writes the log without holding it up, and tells what it was doing when it froze.
#include "platform.h"
#include "pool.h"

#include <chrono>
#include <cstdlib>
#include <mutex>
#include <thread>

std::atomic_int picturesShown;

// Never destroyed: the thread may outlive the rest
static auto &lock = *new std::mutex;
static auto &waiting = *new std::string;

void noteLater(const std::string &text) {
    std::lock_guard guard(lock);
    if (waiting.size() < 20000) waiting += text;
}

static void write() {
    std::string text;
    {
        std::lock_guard guard(lock);
        text.swap(waiting);
    }
    if (!text.empty()) note("%s", text.c_str());
}

static void watch() {
    threadRole(Role::Background);
    static char text[6000];
    int seen = -1, still = 0;
    const int LIMIT = getenv("FREEZE") ? atoi(getenv("FREEZE")) : 16; // Half seconds. Counted, not measured: at the HOME menu this thread stands still too
    while (true) {
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
        write();
        int now = picturesShown;
        if (now != seen) {
            if (still >= LIMIT) note("went on after %d s", still / 2);
            seen = now, still = 0;
        } else if (++still == LIMIT || still == LIMIT * 4) {
            describeThreads(text, sizeof(text));
            note("NO PICTURE for %d s, number %d was the last\n%s", still / 2, now, text);
        }
    }
}

void watchStart() {
    new std::thread(watch); // Runs until the system ends the program; the console cannot detach threads
}
