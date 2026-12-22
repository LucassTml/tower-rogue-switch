// Screen, controls, sound and on-screen keyboard. The PC part exists for testing.
#include "io/github/lucasstml/towerrogue/ui/Console.h"
#include "javax/sound/sampled/SourceDataLine.h"
#include "java/lang/String.h"
#include "platform.h"

#include <chrono>
#include <SDL.h>
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <string>

#ifdef __SWITCH__
#include <switch.h>
static PadState pad;
#endif

static SDL_Window *window;
static SDL_Renderer *renderer;
static SDL_Texture *texture;
static SDL_AudioDeviceID audio;

enum { A = 1, B = 2, X = 4, Y = 8, L = 16, R = 32, ZL = 64, ZR = 128, PLUS = 256, MINUS = 512, LEFT = 1024, UP = 2048, RIGHT = 4096, DOWN = 8192, STICK_L = 16384, STICK_R = 32768 };

#ifndef __SWITCH__
// PAD_SCRIPT: lines "frames buttons lx ly rx ry touch x y [name of a picture to save after them]"
static FILE *script;
static int scriptLeft;
static float scripted[8];
static int scriptButtons;
static std::string shot;

int64_t scriptClock; // Scripts play as fast as they can, on a clock of 60 frames a second

static bool scriptStep(float *s, int &buttons) {
    // From where the real clock was: the game must never see time run backwards
    if (!scriptClock) scriptClock = std::chrono::steady_clock::now().time_since_epoch() / std::chrono::nanoseconds(1);
    scriptClock += 16666667;
    if (scriptLeft == 0) {
        char line[256], name[128] = "";
        if (!fgets(line, sizeof(line), script)) return false;
        sscanf(line, "%d %d %f %f %f %f %f %f %f %127s", &scriptLeft, &scriptButtons, &scripted[0], &scripted[1], &scripted[2], &scripted[3], &scripted[4], &scripted[5], &scripted[6], name);
        shot = name;
    }
    scriptLeft--;
    memcpy(s, scripted, 7 * sizeof(float));
    s[7] = 1;
    buttons = scriptButtons;
    return true;
}
#endif

extern float lastPause;
extern int collections;

/// Keeps 60 pictures a second with as little power as possible: the processor runs at its normal 1020 MHz and gets the
/// console's 1785 MHz only while a picture takes too long. Also notes how it went, for the log.
struct Pace {
    using Clock = std::chrono::steady_clock;
    static constexpr double SPEEDUP = 1785.0 / 1020;
    Clock::time_point start, uploading, last;
    bool fast = true, counting = false;
    int slow = 0, easy = 0, quiet = 180; // Quiet pictures before slowing down; more each time that proves wrong
    int frames = 0, late = 0, boosted = 0, seen = 0;
    double sum = 0, worst = 0, upload = 0, time = 0;
    std::string lines; // Written when a screen changes: the SD card would hold up the game

    static double ms(Clock::duration d) { return std::chrono::duration<double, std::milli>(d).count(); }

    void clock(bool on) {
        if (on == fast) return;
        fast = on;
        if (on) quiet = std::min(quiet * 2, 3600);
        slow = easy = 0;
#ifdef __SWITCH__
        appletSetCpuBoostMode(on ? ApmCpuBoostMode_FastLoad : ApmCpuBoostMode_Normal);
#endif
    }

    void begin() { start = Clock::now(); }

    void drawn() { uploading = Clock::now(); }

    void shown() {
        auto now = Clock::now();
        double busy = ms(uploading - start), whole = ms(now - last);
        last = now;
        if (!counting) { // The first one includes loading
            counting = true;
            return;
        }
        if (fast) {
            // Down again after some quiet seconds, if that leaves plenty of room at the lower speed
            easy = busy * SPEEDUP < 9 ? easy + 1 : 0;
            if (easy > quiet) clock(false);
        } else {
            // Up before pictures come late, not after
            slow = busy > 10.5 ? slow + 2 : std::max(0, slow - 1);
            if (slow >= 4 || busy > 14) clock(true);
        }
        frames++, sum += busy, time += whole, upload += ms(now - uploading), boosted += fast;
        worst = std::max(worst, busy), late += whole > 20;
        if (frames == 600) sumUp();
    }

    void sumUp() {
        if (!frames) return;
        char s[200];
        snprintf(s, sizeof(s), "speed: %.1f pictures/s, work %.1f ms (worst %.0f), late %d of %d, fast clock %d%%, %d clean-ups (last %.0f ms)\n",
                frames * 1000 / time, sum / frames, worst, late, frames, boosted * 100 / frames, collections - seen, lastPause);
        seen = collections;
        if (lines.size() < 20000) lines += s;
        frames = late = boosted = 0;
        sum = worst = upload = time = 0;
    }

    void report() {
        sumUp();
        if (lines.empty()) return;
        lines.pop_back();
        note("\n%s", lines.c_str());
        lines.clear();
    }
};

static Pace pace;

extern "C" {

jbool SM_io_github_lucasstml_towerrogue_ui_Console_open_int_int_R_boolean(jcontext ctx, jint w, jint h) {
    note("game data loaded");
#ifdef __SWITCH__
    padConfigureInput(1, HidNpadStyleSet_NpadStandard);
    padInitializeDefault(&pad);
    hidInitializeTouchScreen();
    appletSetScreenShotPermission(AppletScreenShotPermission_Enable);
#else
    if (auto name = getenv("PAD_SCRIPT")) {
        script = fopen(name, "r");
        SDL_SetHint(SDL_HINT_VIDEODRIVER, "dummy");
        SDL_SetHint(SDL_HINT_RENDER_DRIVER, "software");
    }
#endif
    if (SDL_InitSubSystem(SDL_INIT_VIDEO)) return false;
    SDL_SetHint(SDL_HINT_RENDER_SCALE_QUALITY, "1");
    note("video ready");
    window = SDL_CreateWindow("Twice Cursed", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, w, h, 0);
#ifndef __SWITCH__
    if (script) renderer = SDL_CreateRenderer(window, -1, 0);
#endif
    if (window && !renderer) renderer = SDL_CreateRenderer(window, -1, SDL_RENDERER_PRESENTVSYNC);
    if (window && !renderer) renderer = SDL_CreateRenderer(window, -1, 0);
    if (renderer) texture = SDL_CreateTexture(renderer, SDL_PIXELFORMAT_ARGB8888, SDL_TEXTUREACCESS_STREAMING, w, h);
    note("screen: window %d, renderer %d, texture %d", window != nullptr, renderer != nullptr, texture != nullptr);
    if (!texture) note("screen: %s", SDL_GetError());
    else SDL_SetTextureBlendMode(texture, SDL_BLENDMODE_NONE);
    return texture != nullptr;
}

jint SM_io_github_lucasstml_towerrogue_ui_Console_poll_Array1_float_R_int(jcontext ctx, jobject state) {
    pace.begin();
    auto s = (float *) ((jarray) NULL_CHECK(state))->data;
    int buttons = 0;
    SDL_Event event;
    bool quit = false;
    while (SDL_PollEvent(&event)) if (event.type == SDL_QUIT) quit = true;
#ifdef __SWITCH__
    if (!appletMainLoop()) return -1;
    padUpdate(&pad);
    u64 b = padGetButtons(&pad);
    static const struct { u64 from; int to; } MAP[] = {
            { HidNpadButton_A, A }, { HidNpadButton_B, B }, { HidNpadButton_X, X }, { HidNpadButton_Y, Y }, { HidNpadButton_L, L }, { HidNpadButton_R, R },
            { HidNpadButton_ZL, ZL }, { HidNpadButton_ZR, ZR }, { HidNpadButton_Plus, PLUS }, { HidNpadButton_Minus, MINUS }, { HidNpadButton_Left, LEFT },
            { HidNpadButton_Up, UP }, { HidNpadButton_Right, RIGHT }, { HidNpadButton_Down, DOWN }, { HidNpadButton_StickL, STICK_L }, { HidNpadButton_StickR, STICK_R },
    };
    for (auto &m : MAP) if (b & m.from) buttons |= m.to;
    auto l = padGetStickPos(&pad, 0), r = padGetStickPos(&pad, 1);
    s[0] = (float) l.x / JOYSTICK_MAX, s[1] = (float) -l.y / JOYSTICK_MAX, s[2] = (float) r.x / JOYSTICK_MAX, s[3] = (float) -r.y / JOYSTICK_MAX;
    HidTouchScreenState touch{};
    s[4] = 0;
    if (hidGetTouchScreenStates(&touch, 1) && touch.count > 0) s[4] = 1, s[5] = (float) touch.touches[0].x, s[6] = (float) touch.touches[0].y;
    s[8] = (float) touch.count;
    s[7] = appletGetFocusState() == AppletFocusState_InFocus;
#else
    if (script) return scriptStep(s, buttons) && !quit ? buttons : -1;
    auto k = SDL_GetKeyboardState(nullptr);
    static const struct { int from, to; } MAP[] = {
            { SDL_SCANCODE_Z, A }, { SDL_SCANCODE_X, B }, { SDL_SCANCODE_C, X }, { SDL_SCANCODE_V, Y }, { SDL_SCANCODE_Q, L }, { SDL_SCANCODE_E, R }, { SDL_SCANCODE_LSHIFT, ZL },
            { SDL_SCANCODE_SPACE, ZR }, { SDL_SCANCODE_RETURN, PLUS }, { SDL_SCANCODE_BACKSPACE, MINUS }, { SDL_SCANCODE_1, LEFT }, { SDL_SCANCODE_2, UP }, { SDL_SCANCODE_3, RIGHT },
            { SDL_SCANCODE_4, DOWN }, { SDL_SCANCODE_T, STICK_L },
    };
    for (auto &m : MAP) if (k[m.from]) buttons |= m.to;
    s[0] = (float) (k[SDL_SCANCODE_RIGHT] - k[SDL_SCANCODE_LEFT]), s[1] = (float) (k[SDL_SCANCODE_DOWN] - k[SDL_SCANCODE_UP]);
    s[2] = (float) (k[SDL_SCANCODE_D] - k[SDL_SCANCODE_A]), s[3] = (float) (k[SDL_SCANCODE_S] - k[SDL_SCANCODE_W]);
    int x, y;
    s[4] = SDL_GetMouseState(&x, &y) & 1 ? 1 : 0, s[5] = (float) x, s[6] = (float) y;
    s[7] = SDL_GetKeyboardFocus() == window;
#endif
    return quit ? -1 : buttons;
}

void SM_io_github_lucasstml_towerrogue_ui_Console_show_Array1_int_int_int(jcontext ctx, jobject pixels, jint w, jint h) {
    auto data = ((jarray) NULL_CHECK(pixels))->data;
#ifndef __SWITCH__
    if (getenv("FRAME_LOG")) {
        // Processor time of this thread per frame, every 30 frames
        static double before, sum, worst;
        static int frames;
        timespec t{};
        clock_gettime(CLOCK_THREAD_CPUTIME_ID, &t);
        double at = (double) t.tv_sec * 1e3 + (double) t.tv_nsec / 1e6;
        if (before > 0) sum += at - before, worst = std::max(worst, at - before);
        before = at;
        if (before > 0 && getenv("SLOW") && sum > 0) {
            static double last;
            double one = frames % 30 ? sum - last : sum;
            last = sum;
            if (one > atof(getenv("SLOW"))) fprintf(stderr, "slow: picture %d, %.2f ms\n", frames, one);
        }
        if (++frames % 30 == 0) {
            fprintf(stderr, "frame: %.2f ms, worst %.2f\n", sum / 30, worst);
            sum = worst = 0;
        }
    }
    if (script && scriptLeft == 0 && !shot.empty()) {
        auto surface = SDL_CreateRGBSurfaceWithFormatFrom(data, w, h, 32, w * 4, SDL_PIXELFORMAT_XRGB8888);
        SDL_SaveBMP(surface, shot.c_str());
        SDL_FreeSurface(surface);
        shot.clear();
    }
#endif
    SDL_UpdateTexture(texture, nullptr, data, w * 4);
    pace.drawn();
    Waiting waiting(ctx);
    SDL_RenderCopy(renderer, texture, nullptr, nullptr);
    SDL_RenderPresent(renderer);
#ifdef __SWITCH__
    static bool shown;
    if (!shown) note("first picture shown");
    shown = true;
#endif
    pace.shown();
}

jobject SM_io_github_lucasstml_towerrogue_ui_Console_keyboard_java_lang_String_java_lang_String_int_R_java_lang_String(jcontext ctx, jobject hint, jobject old, jint max) {
    std::string answer, guide = hint ? stringToNative(ctx, (jstring) hint) : "", start = old ? stringToNative(ctx, (jstring) old) : "";
    bool good = false;
    {
        Waiting waiting(ctx);
#ifdef __SWITCH__
        SwkbdConfig config;
        if (R_SUCCEEDED(swkbdCreate(&config, 0))) {
            char out[512] = "";
            swkbdConfigMakePresetDefault(&config);
            swkbdConfigSetGuideText(&config, guide.c_str());
            swkbdConfigSetInitialText(&config, start.c_str());
            swkbdConfigSetStringLenMax(&config, max);
            good = R_SUCCEEDED(swkbdShow(&config, out, sizeof(out)));
            swkbdClose(&config);
            answer = out;
        }
#else
        if (auto text = getenv("PAD_TEXT")) good = true, answer = text;
#endif
    }
    return good ? (jobject) stringFromNative(ctx, answer.c_str()) : nullptr;
}

void tidyHeap(jcontext ctx);

void SM_io_github_lucasstml_towerrogue_ui_Console_tidy(jcontext ctx) {
    pace.report();
    tidyHeap(ctx);
    pace.quiet = 180;
    pace.counting = false;
}

void SM_io_github_lucasstml_towerrogue_ui_Console_breathe(jcontext ctx) {
    tidyHeap(ctx);
}

void SM_io_github_lucasstml_towerrogue_ui_Console_close(jcontext ctx) {
    pace.report();
    if (texture) SDL_DestroyTexture(texture);
    if (renderer) SDL_DestroyRenderer(renderer);
    if (window) SDL_DestroyWindow(window);
    texture = nullptr, renderer = nullptr, window = nullptr;
    SDL_Quit();
#ifdef __SWITCH__
    appletSetCpuBoostMode(ApmCpuBoostMode_Normal);
#endif
}

void SM_io_github_lucasstml_towerrogue_ui_Console_releaseFiles(jcontext ctx) {
#ifdef __SWITCH__
    romfsExit();
#endif
}

void SM_io_github_lucasstml_towerrogue_ui_Console_relaunch_java_lang_String(jcontext ctx, jobject path) {
    auto p = stringToNative(ctx, (jstring) NULL_CHECK(path));
#ifdef __SWITCH__
    if (envHasNextLoad()) envSetNextLoad(p, p);
#else
    fprintf(stderr, "relaunch %s\n", p);
#endif
}

// ---- sound

jbool SM_javax_sound_sampled_SourceDataLine_open_int_int_R_boolean(jcontext ctx, jint rate, jint channels) {
#ifndef __SWITCH__
    if (getenv("PAD_SCRIPT")) SDL_SetHint(SDL_HINT_AUDIODRIVER, "dummy");
#endif
    if (SDL_InitSubSystem(SDL_INIT_AUDIO)) return false;
    SDL_AudioSpec want{};
    want.freq = rate, want.format = AUDIO_S16LSB, want.channels = (Uint8) channels, want.samples = 1024;
    audio = SDL_OpenAudioDevice(nullptr, 0, &want, nullptr, 0);
    note("sound: %s", audio ? "ready" : SDL_GetError());
    return audio != 0;
}

jint SM_javax_sound_sampled_SourceDataLine_queued_R_int(jcontext ctx) {
    return (jint) SDL_GetQueuedAudioSize(audio);
}

void SM_javax_sound_sampled_SourceDataLine_queue_Array1_byte_int_int(jcontext ctx, jobject bytes, jint off, jint n) {
    SDL_QueueAudio(audio, (char *) ((jarray) NULL_CHECK(bytes))->data + off, n);
}

void SM_javax_sound_sampled_SourceDataLine_start0(jcontext ctx) {
    SDL_PauseAudioDevice(audio, 0);
}

void SM_javax_sound_sampled_SourceDataLine_close0(jcontext ctx) {
    if (audio) SDL_CloseAudioDevice(audio);
    audio = 0;
}

}
