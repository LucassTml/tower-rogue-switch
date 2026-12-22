// The intro as a video: far less work than playing its battles live.
#include "Clearwing.h"
#include "pool.h"
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

extern "C" {
#include <libavcodec/avcodec.h>
}

void note(const char *format, ...);

namespace {

constexpr int FPS = 30, CHUNK = 1 << 16;

/// The decoder hands over the parts (slices) of a picture; they are decoded on the same cores as the game's drawing.
int decodeParts(AVCodecContext *c, int (*part)(AVCodecContext *, void *), void *args, int *results, int n, int size) {
    inParallel(n, [&](int i) {
        int r = part(c, (char *) args + (size_t) i * size);
        if (results) results[i] = r;
    });
    return 0;
}

struct Film {
    FILE *file = nullptr;
    AVCodecContext *codec = nullptr;
    AVCodecParserContext *parser = nullptr;
    AVPacket *packet = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    std::vector<uint8_t> buffer = std::vector<uint8_t>(CHUNK + AV_INPUT_BUFFER_PADDING_SIZE);
    size_t at = 0, filled = 0;
    int count = 0; // Pictures decoded so far
    bool flushed = false, ended = false;

    ~Film() {
        av_frame_free(&frame);
        av_packet_free(&packet);
        if (parser) av_parser_close(parser);
        avcodec_free_context(&codec);
        if (file) fclose(file);
    }

    bool open(const std::string &path) {
        file = fopen(path.c_str(), "rb");
        auto decoder = avcodec_find_decoder(AV_CODEC_ID_H264);
        if (!file || !decoder) return false;
        codec = avcodec_alloc_context3(decoder);
        parser = av_parser_init(AV_CODEC_ID_H264);
        if (!codec || !parser) return false;
        codec->thread_type = FF_THREAD_SLICE;
        codec->thread_count = 4;
        if (avcodec_open2(codec, decoder, nullptr) < 0) return false;
        codec->execute = decodeParts;
        return true;
    }

    /// Gives the decoder the next piece of the file.
    void feed() {
        while (true) {
            if (at == filled) {
                at = 0, filled = fread(buffer.data(), 1, CHUNK, file);
                memset(buffer.data() + filled, 0, AV_INPUT_BUFFER_PADDING_SIZE);
            }
            bool last = filled == 0;
            uint8_t *data = nullptr;
            int size = 0;
            at += av_parser_parse2(parser, codec, &data, &size, buffer.data() + at, (int) (filled - at), AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
            if (size) {
                packet->data = data, packet->size = size;
                avcodec_send_packet(codec, packet);
                return;
            }
            if (last) {
                flushed = true;
                avcodec_send_packet(codec, nullptr);
                return;
            }
        }
    }

    bool next() {
        while (!ended) {
            int r = avcodec_receive_frame(codec, frame);
            if (r == 0) {
                count++;
                return true;
            }
            if (r != AVERROR(EAGAIN) || flushed) ended = true;
            else feed();
        }
        return false;
    }

    /// Video colours (BT.709, 16 to 235) to the screen's.
    void paint(uint32_t *out) const {
        int w = std::min(frame->width, 1280), h = std::min(frame->height, 720);
        inParallel(6, [&](int k) {
            int u[1280], v[1280];
            for (int y = h * k / 6; y < h * (k + 1) / 6; y++) {
                const uint8_t *l = frame->data[0] + (ptrdiff_t) y * frame->linesize[0];
                const uint8_t *cb = frame->data[1] + (ptrdiff_t) (y / 2) * frame->linesize[1], *cr = frame->data[2] + (ptrdiff_t) (y / 2) * frame->linesize[2];
                for (int x = 0; x < w / 2; x++) u[2 * x] = u[2 * x + 1] = cb[x] - 128, v[2 * x] = v[2 * x + 1] = cr[x] - 128;
                uint32_t *d = out + y * 1280;
                for (int x = 0; x < w; x++) {
                    int c = 298 * (l[x] - 16) + 128;
                    int r = (c + 459 * v[x]) >> 8, g = (c - 55 * u[x] - 136 * v[x]) >> 8, b = (c + 541 * u[x]) >> 8;
                    r = r < 0 ? 0 : r > 255 ? 255 : r, g = g < 0 ? 0 : g > 255 ? 255 : g, b = b < 0 ? 0 : b > 255 ? 255 : b;
                    d[x] = 0xFF000000 | r << 16 | g << 8 | b;
                }
            }
        });
    }
};

std::unique_ptr<Film> film;

}

std::string resourcePath(jcontext ctx, jobject name);

extern "C" {

jbool SM_io_github_lucasstml_towerrogue_ui_Film_open_java_lang_String_R_boolean(jcontext ctx, jobject name) {
    film = std::make_unique<Film>();
    if (film->open(resourcePath(ctx, name))) return true;
    film.reset();
    return false;
}

jbool SM_io_github_lucasstml_towerrogue_ui_Film_show_double_Array1_int_R_boolean(jcontext ctx, jdouble t, jobject out) {
    if (!film) return false;
    int wanted = (int) (t * FPS) + 1, behind = wanted - film->count;
    if (behind <= 0) return true;
    // Far behind (the game was held up): catch up over a few pictures
    bool fresh = false;
    for (int i = 0; i < std::min(behind, 4); i++) {
        if (!film->next()) break;
        fresh = true;
    }
    if (fresh) film->paint((uint32_t *) ((jarray) NULL_CHECK(out))->data);
    return !film->ended;
}

void SM_io_github_lucasstml_towerrogue_ui_Film_close(jcontext ctx) {
    film.reset();
}

void SM_io_github_lucasstml_towerrogue_ui_Film_save_java_lang_String_Array1_int(jcontext ctx, jobject path, jobject picture) {
#ifndef __SWITCH__
    static FILE *f = fopen(stringToNative(ctx, (jstring) path), "wb");
    auto a = (jarray) picture;
    if (f) fwrite(a->data, 4, a->length, f);
    fflush(f);
#endif
}

}
