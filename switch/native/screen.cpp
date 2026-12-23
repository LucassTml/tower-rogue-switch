// Pictures to the screen without the graphics chip: the game draws everything itself, so the finished picture goes
// straight into the memory the console shows. A thread of its own hands pictures over and waits for the screen; the
// game works on the next one meanwhile.
#include "screen.h"
#include "platform.h"
#include "pool.h"

#include <condition_variable>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>

#ifdef __SWITCH__
#include <switch.h>
#else
#include <chrono>
#include <cstdio>
#endif

static constexpr int BLOCK_ROWS = 128, BLOCK_BYTES = 64 * BLOCK_ROWS; // The screen's memory comes in blocks of 64 bytes x 128 rows

/// Rows of blocks from..to of a picture in the order the screen reads them (the one libnx's framebufferEnd makes),
/// with red and blue swapped as the screen wants them. w is a multiple of 16, h one of 8.
static void arrange(const uint32_t *__restrict from, int w, int h, uint32_t *__restrict to, int block) {
    int columns = w / 16;
    auto out = to + (size_t) block * columns * (BLOCK_BYTES / 4);
    for (int column = 0; column < columns; column++) {
        for (int y = block * BLOCK_ROWS; y < (block + 1) * BLOCK_ROWS; y += 8, out += 128) {
            if (y >= h) continue;
            auto in = from + (size_t) y * w + column * 16;
            for (int i = 0; i < 32; i++) {
                auto s = in + (size_t) ((i >> 1 & 6) | (i & 1)) * w + ((i << 3 & 16) | (i << 1 & 32)) / 4;
                auto d = out + i * 4;
                for (int k = 0; k < 4; k++) d[k] = 0xFF000000 | (s[k] & 0xFF00) | (s[k] >> 16 & 0xFF) | (s[k] & 0xFF) << 16;
            }
        }
    }
}

static int width, height;

#ifdef __SWITCH__
static Framebuffer frames;

static bool create() {
    Result r = framebufferCreate(&frames, nwindowGetDefault(), width, height, PIXEL_FORMAT_RGBA_8888, 3);
    if (R_FAILED(r) || frames.stride != (u32) width * 4) {
        note("plain screen: %x, row %u", r, frames.stride);
        if (R_SUCCEEDED(r)) framebufferClose(&frames);
        return false;
    }
    return true;
}

static void *begin() { return framebufferBegin(&frames, nullptr); }

static void end() { framebufferEnd(&frames); }
#else
// PRESENT=1 tests all this on a PC: three buffers, and every picture is put back in order and compared
static std::vector<uint32_t> buffers[3];
static std::vector<uint32_t> expected;
static int current, checked;

static bool create() {
    if (!getenv("PRESENT")) return false;
    for (auto &b : buffers) b.assign((size_t) width * ((height + BLOCK_ROWS - 1) / BLOCK_ROWS * BLOCK_ROWS), 0);
    return true;
}

static void *begin() {
    std::this_thread::sleep_for(std::chrono::microseconds(checked * 7919 % 3000));
    current = (current + 1) % 3;
    return buffers[current].data();
}

static void end() {
    auto &b = buffers[current];
    for (int y = 0; y < height; y++)
        for (int x = 0; x < width; x++) {
            int bx = x * 4, i = (bx & 16) >> 3 | (bx & 32) >> 1 | (y & 1) | (y & 6) << 1;
            size_t at = (size_t) (y / 128) * (width / 16) * 8192 + bx / 64 * 8192 + y % 128 / 8 * 512 + i * 16 + bx % 16;
            uint32_t v = b[at / 4], e = expected[(size_t) y * width + x];
            if (v != (0xFF000000 | (e & 0xFF00) | (e >> 16 & 255) | (e & 255) << 16)) {
                fprintf(stderr, "PRESENT: wrong pixel %d,%d in picture %d\n", x, y, checked);
                abort();
            }
        }
    checked++;
}

void presentReport() { if (checked) fprintf(stderr, "PRESENT: %d pictures right\n", checked); }
#endif

// Never destroyed: the presenter still waits on them when the program ends
static auto &lock = *new std::mutex;
static auto &change = *new std::condition_variable;
static void *target; // The buffer to fill, or null while the presenter has it

static void presenter() {
    threadRole(Role::Presenter);
    while (true) {
        auto next = begin(); // Waits for the screen
        std::unique_lock guard(lock);
        target = next;
        change.notify_all();
        change.wait(guard, [] { return !target; });
        guard.unlock();
        end();
    }
}

bool screenOpen(int w, int h) {
    width = w, height = h;
    if (w % 16 || h % 8 || !create()) return false;
    try {
        std::thread(presenter).detach(); // Until the system ends the program
    } catch (...) {
        note("no presenter thread");
        abort();
    }
    return true;
}

void screenWait() {
    std::unique_lock guard(lock);
    change.wait(guard, [] { return target; });
}

void screenShow(const uint32_t *pixels) {
    auto to = (uint32_t *) target;
    inParallel((height + BLOCK_ROWS - 1) / BLOCK_ROWS, [&](int i) { arrange(pixels, width, height, to, i); });
#ifndef __SWITCH__
    expected.assign(pixels, pixels + (size_t) width * height);
#endif
    std::lock_guard guard(lock);
    target = nullptr;
    change.notify_all();
}
