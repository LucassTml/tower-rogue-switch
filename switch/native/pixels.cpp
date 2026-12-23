// The battlefield's canvas (ui/pixel/PixelBuffer): the same arithmetic as the Java original, a row at a time so
// that the compiler can use the processor's vector instructions.
#include "io/github/lucasstml/towerrogue/ui/pixel/PixelBuffer.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>
#include "pool.h"

namespace {

constexpr int DOT = 2;

inline int32_t mix(int32_t a, int32_t b, int32_t t) {
    int32_t rb = a & 0xFF00FF, g = a & 0xFF00;
    rb += (((b & 0xFF00FF) - rb) * t) >> 8;
    g += (((b & 0xFF00) - g) * t) >> 8;
    return (rb & 0xFF00FF) | (g & 0xFF00);
}

typedef uint8_t HalfBytes __attribute__((vector_size(8)));
typedef uint16_t Words __attribute__((vector_size(16)));

/// One colour over n pixels, four at a time: mix for every channel on its own. t is below 256.
inline void tint(int32_t *__restrict d, int n, int32_t rgb, int32_t t) {
    uint16_t keep = (uint16_t) (256 - t), r = (uint16_t) ((rgb >> 16 & 255) * t), g = (uint16_t) ((rgb >> 8 & 255) * t), b = (uint16_t) ((rgb & 255) * t);
    const Words add = { b, g, r, 0, b, g, r, 0 }, k = { keep, keep, keep, 0, keep, keep, keep, 0 };
    int i = 0;
    for (; i + 4 <= n; i += 4) {
        HalfBytes low, high;
        memcpy(&low, d + i, 8), memcpy(&high, d + i + 2, 8);
        low = __builtin_convertvector((__builtin_convertvector(low, Words) * k + add) >> 8, HalfBytes);
        high = __builtin_convertvector((__builtin_convertvector(high, Words) * k + add) >> 8, HalfBytes);
        memcpy(d + i, &low, 8), memcpy(d + i + 2, &high, 8);
    }
    for (; i < n; i++) {
        uint32_t v = (uint32_t) d[i];
        d[i] = (int32_t) (((v >> 16 & 255) * keep + r) >> 8 << 16 | ((v >> 8 & 255) * keep + g) >> 8 << 8 | ((v & 255) * keep + b) >> 8);
    }
}

inline int snap(double v) { return (int) std::floor(v / DOT + 0.5) * DOT; }

struct Canvas {
    int32_t *data;
    int w, h, head; // h without the head
    int from, to; // Only these rows are drawn, counted from the top of the picture
    int stride; // From one row to the next in data

    /// Whether anything between two heights (in canvas coordinates) can be in these rows.
    bool meets(double top, double bottom) const { return bottom + head + 4 >= from && top + head - 4 < to; }

    void rect(int x, int y, int rw, int rh, int32_t rgb, int32_t alpha) const {
        int x0 = std::max(0, x), y0 = std::max(from, y + head), x1 = std::min(w, x + rw), y1 = std::min(to, y + rh + head);
        if (alpha <= 0 || x0 >= x1) return;
        int n = x1 - x0;
        for (int yy = y0; yy < y1; yy++) {
            int32_t *__restrict d = data + yy * stride + x0;
            if (alpha >= 256) for (int i = 0; i < n; i++) d[i] = rgb;
            else if (n <= 4) for (int i = 0; i < n; i++) {
                asm("" : "+r"(i)); // Most particles are this small: no vector set-up for them
                d[i] = mix(d[i], rgb, alpha);
            }
            else tint(d, n, rgb, alpha);
        }
    }

    /// Art pixels from ax to bx, both included, on one line.
    void span(int ax, int bx, int ay, int32_t rgb, int32_t alpha) const {
        rect(ax * DOT, ay * DOT, (bx - ax + 1) * DOT, DOT, rgb, alpha);
    }

    void dot(double x, double y, int size, int32_t rgb, int32_t alpha) const {
        int s = size * DOT;
        rect(snap(x - s / 2.0), snap(y - s / 2.0), s, s, rgb, alpha);
    }
};

bool on(int x, int y, int dash, double phase, double r) {
    double len = (std::atan2((double) y, (double) x) + phase) * r;
    return ((int) std::floor(len / dash) & 1) == 0;
}

/// One drawing order. Orders for the battlefield are collected and then carried out by several cores at once, each
/// drawing its own rows, which gives the same picture as one after the other.
struct Order {
    enum Kind : uint8_t { RECT, LINE, RING, ELLIPSE, BLIT, ARC, COPY, GREY } kind;
    bool flag;
    int32_t rgb, alpha;
    union {
        struct { int x, y, w, h; } rect;
        struct { double a, b, c, d; int size, dash; } shape;
        struct { const int32_t *art; int x, y; int16_t fw, left, top, right, bottom, scale; int32_t tint, tintA; } blit;
        const int32_t *from;
    };

    /// The first and last heights this can touch, in canvas coordinates and rather too far apart than too close.
    std::pair<double, double> heights() const {
        switch (kind) {
            case RECT: return { rect.y, rect.y + rect.h };
            case LINE: return { std::min(shape.b, shape.d) - shape.size * DOT, std::max(shape.b, shape.d) + shape.size * DOT };
            case RING: return { shape.b - shape.c, shape.b + shape.c };
            case ELLIPSE: return { shape.b - shape.d, shape.b + shape.d };
            case BLIT: return { blit.y + blit.top * blit.scale, blit.y + blit.bottom * blit.scale };
            case ARC: return { shape.b - shape.c - shape.size * DOT, shape.b + shape.c + shape.size * DOT };
            default: return { -1e9, 1e9 };
        }
    }

    void draw(const Canvas &c) const {
        switch (kind) {
            case RECT: c.rect(rect.x, rect.y, rect.w, rect.h, rgb, alpha); break;
            case LINE: line(c); break;
            case RING: ring(c); break;
            case ELLIPSE: ellipse(c); break;
            case BLIT: sprite(c); break;
            case ARC: arc(c); break;
            case COPY: for (int y = c.from; y < c.to; y++) memcpy(c.data + y * c.stride, from + y * c.w, (size_t) c.w * 4); break;
            case GREY: grey(c); break;
        }
    }

    void line(const Canvas &c) const {
        double x1 = shape.a, y1 = shape.b, x2 = shape.c, y2 = shape.d;
        int size = shape.size, s = size * DOT;
        if (!c.meets(std::min(y1, y2) - s, std::max(y1, y2) + s)) return;
        bool flat = std::abs(x2 - x1) >= std::abs(y2 - y1);
        double span = flat ? x2 - x1 : y2 - y1;
        int n = (int) (std::abs(span) / DOT), last = INT32_MIN;
        for (int i = 0; i <= n; i++) {
            double t = n == 0 ? 0 : i / (double) n;
            int x = snap(x1 + (x2 - x1) * t - (flat ? 0 : s / 2.0)), y = snap(y1 + (y2 - y1) * t - (flat ? s / 2.0 : 0));
            if ((flat ? x : y) == last) continue;
            last = flat ? x : y;
            c.rect(x, y, flat ? DOT : s, flat ? s : DOT, rgb, alpha);
        }
    }

    void ring(const Canvas &c) const {
        double cx = shape.a, cy = shape.b, R = shape.c / DOT, in = std::max(0.0, R - shape.size);
        if (!c.meets(cy - shape.c, cy + shape.c)) return;
        int acx = (int) std::floor(cx / DOT), acy = (int) std::floor(cy / DOT), m = (int) std::ceil(R), dash = shape.dash;
        for (int y = -m; y <= m; y++) {
            double o2 = R * R - y * y, i2 = in * in - y * y;
            int row = (acy + y) * DOT + c.head;
            if (o2 < 0 || row + DOT <= c.from || row >= c.to) continue;
            int xo = (int) std::floor(std::sqrt(o2)), xi = i2 > 0 ? (int) std::floor(std::sqrt(i2)) + 1 : 0;
            if (xi > xo) continue;
            if (dash == 0) {
                if (xi == 0) c.span(acx - xo, acx + xo, acy + y, rgb, alpha);
                else {
                    c.span(acx - xo, acx - xi, acy + y, rgb, alpha);
                    c.span(acx + xi, acx + xo, acy + y, rgb, alpha);
                }
            } else for (int x = xi; x <= xo; x++) {
                if (on(x, y, dash, shape.d, R)) c.span(acx + x, acx + x, acy + y, rgb, alpha);
                if (x != 0 && on(-x, y, dash, shape.d, R)) c.span(acx - x, acx - x, acy + y, rgb, alpha);
            }
        }
    }

    void ellipse(const Canvas &c) const {
        double cx = shape.a, cy = shape.b, ax = shape.c / DOT, ay = shape.d / DOT;
        if (!c.meets(cy - shape.d, cy + shape.d)) return;
        int acx = (int) std::floor(cx / DOT), acy = (int) std::floor(cy / DOT), m = (int) std::floor(ay);
        for (int y = -m; y <= m; y++) {
            int row = (acy + y) * DOT + c.head;
            if (row + DOT <= c.from || row >= c.to) continue;
            double k = ax * std::sqrt(std::max(0.0, 1 - (y * y) / (ay * ay)));
            int span = std::isfinite(k) ? (int) std::floor(k) : 0; // 0 / 0: Java makes a zero of it
            if (!flag) c.span(acx - span, acx + span, acy + y, rgb, alpha);
            else for (int x = -span; x <= span; x++) if (((acx + x + acy + y) & 1) == 0) c.span(acx + x, acx + x, acy + y, rgb, alpha);
        }
    }

    void arc(const Canvas &c) const {
        if (!c.meets(shape.b - shape.c - shape.size * DOT, shape.b + shape.c + shape.size * DOT)) return;
        int n = (int) (shape.c * M_PI * 2 / DOT);
        for (int i = 0; i < n * shape.d; i++) {
            double a = -M_PI / 2 + i * M_PI * 2 / n;
            c.dot(shape.a + std::cos(a) * shape.c, shape.b + std::sin(a) * shape.c, shape.size, rgb, alpha);
        }
    }

    void grey(const Canvas &c) const {
        for (int row = c.from; row < c.to; row++) for (int32_t *d = c.data + row * c.stride, *end = d + c.w; d < end; d++) {
            int32_t v = *d, y = ((v >> 16 & 255) * 77 + (v >> 8 & 255) * 150 + (v & 255) * 29) >> 8;
            *d = mix(v, y * 0x010101, alpha);
        }
    }

    void sprite(const Canvas &c) const {
        auto data = c.data;
        int w = c.w, stride = c.stride, x = blit.x, y = blit.y, fw = blit.fw, left = blit.left, right = blit.right, scale = blit.scale, tint = blit.tint, tintA = blit.tintA;
        if (!c.meets(y + blit.top * scale, y + blit.bottom * scale)) return;
        bool within = scale == 2 && alpha >= 256 && x >= 0 && x + fw * 2 <= w;
        for (int sy = blit.top; sy < blit.bottom; sy++) {
            int dy = y + sy * scale + c.head, ya = std::max(c.from, dy), yb = std::min(c.to, dy + scale);
            if (ya >= yb) continue;
            if (within && yb - ya == 2) {
                // The common case, fully on the canvas and opaque: every art pixel becomes a 2x2 block
                int step = flag ? -2 : 2;
                int32_t *p = data + dy * stride + x + (flag ? fw - 1 - left : left) * 2;
                const int32_t *s = blit.art + sy * fw + left;
                for (int n = right - left; n > 0; n--, s++, p += step) {
                    int32_t v = *s, a = (int32_t) ((uint32_t) v >> 24);
                    if (a == 0) continue;
                    if (tintA > 0) v = mix(v, tint, tintA);
                    if (a == 255) {
                        v &= 0xFFFFFF;
                        p[0] = p[1] = p[stride] = p[stride + 1] = v;
                    } else {
                        p[0] = mix(p[0], v, a), p[1] = mix(p[1], v, a), p[stride] = mix(p[stride], v, a), p[stride + 1] = mix(p[stride + 1], v, a);
                    }
                }
                continue;
            }
            for (int sx = left; sx < right; sx++) {
                int32_t v = blit.art[sy * fw + sx], a = (int32_t) ((uint32_t) v >> 24);
                if (a == 0) continue;
                int dx = x + (flag ? fw - 1 - sx : sx) * scale, xa = std::max(0, dx), xb = std::min(w, dx + scale);
                if (xa >= xb) continue;
                v &= 0xFFFFFF;
                if (tintA > 0) v = mix(v, tint, tintA);
                int k = a == 255 ? alpha : (a * alpha) >> 8;
                for (int yy = ya; yy < yb; yy++) {
                    int32_t *row = data + yy * stride;
                    for (int xx = xa; xx < xb; xx++) row[xx] = k >= 256 ? v : mix(row[xx], v, k);
                }
            }
        }
    }
};

std::vector<Order> orders;
struct Rows { int16_t top, bottom; };
std::vector<Rows> rowsOf; // Of the picture, for each order: small enough to look through quickly
Canvas collecting; // The canvas whose orders wait
const int32_t *collector; // What the orders call it: they may end up on another picture

/// Draws at once, or later if the canvas collects its orders.
void add(jobject d, int w, int h, int head, const Order &o) {
    auto data = (int32_t *) ((jarray) d)->data;
    if (data == collector) orders.push_back(o);
    else o.draw({ data, w, h, head, 0, h + head, w });
}

void drawAll() {
    if (orders.empty()) return;
    constexpr int BANDS = 8;
    int rows = collecting.h + collecting.head;
    rowsOf.resize(orders.size());
    for (size_t i = 0; i < orders.size(); i++) {
        auto [top, bottom] = orders[i].heights();
        top += collecting.head - 4, bottom += collecting.head + 5;
        // Written so that a height that is no number counts as everywhere
        rowsOf[i] = { (int16_t) (!(top > -32000) ? -32000 : std::min(top, 32000.0)), (int16_t) (!(bottom < 32000) ? 32000 : std::max(bottom, -32000.0)) };
    }
    inParallel(BANDS, [&](int i) {
        auto c = collecting;
        // Even, so that art pixels are never cut in two
        c.from = rows * i / BANDS & ~1, c.to = i == BANDS - 1 ? rows : rows * (i + 1) / BANDS & ~1;
        for (size_t k = 0; k < orders.size(); k++) if (rowsOf[k].bottom >= c.from && rowsOf[k].top < c.to) orders[k].draw(c);
    });
    orders.clear();
}

}

#define PIXELS(name) SM_io_github_lucasstml_towerrogue_ui_pixel_PixelBuffer_##name

extern "C" {

void PIXELS(rect0_Array1_int_int_int_int_int_int_int_int_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jint x, jint y, jint rw, jint rh, jint rgb, jint alpha) {
    Order o{ Order::RECT, false, rgb, alpha };
    o.rect = { x, y, rw, rh };
    add(d, w, h, head, o);
}

void PIXELS(line0_Array1_int_int_int_int_double_double_double_double_int_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jdouble x1, jdouble y1, jdouble x2, jdouble y2, jint size, jint rgb, jint alpha) {
    Order o{ Order::LINE, false, rgb, alpha };
    o.shape = { x1, y1, x2, y2, size, 0 };
    add(d, w, h, head, o);
}

void PIXELS(ring0_Array1_int_int_int_int_double_double_double_int_int_int_int_double)(jcontext ctx, jobject d, jint w, jint h, jint head, jdouble cx, jdouble cy, jdouble r, jint thick, jint rgb, jint alpha, jint dash, jdouble phase) {
    Order o{ Order::RING, false, rgb, alpha };
    o.shape = { cx, cy, r, phase, thick, dash };
    add(d, w, h, head, o);
}

void PIXELS(ellipse0_Array1_int_int_int_int_double_double_double_double_int_int_boolean)(jcontext ctx, jobject d, jint w, jint h, jint head, jdouble cx, jdouble cy, jdouble rx, jdouble ry, jint rgb, jint alpha, jbool dither) {
    Order o{ Order::ELLIPSE, (bool) dither, rgb, alpha };
    o.shape = { cx, cy, rx, ry, 0, 0 };
    add(d, w, h, head, o);
}

void PIXELS(blit0_Array1_int_int_int_int_Array1_int_int_int_int_int_int_int_int_int_boolean_int_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jobject art, jint fw, jint left, jint top, jint right, jint bottom, jint x, jint y, jint scale, jbool flip, jint tint, jint tintA, jint alpha) {
    Order o{ Order::BLIT, (bool) flip, 0, alpha };
    o.blit = { (const int32_t *) ((jarray) art)->data, x, y, (int16_t) fw, (int16_t) left, (int16_t) top, (int16_t) right, (int16_t) bottom, (int16_t) scale, tint, tintA };
    add(d, w, h, head, o);
}

void PIXELS(arc0_Array1_int_int_int_int_double_double_double_int_double_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jdouble cx, jdouble cy, jdouble r, jint thick, jdouble part, jint rgb, jint alpha) {
    Order o{ Order::ARC, false, rgb, alpha };
    o.shape = { cx, cy, r, part, thick, 0 };
    add(d, w, h, head, o);
}

void PIXELS(copy0_Array1_int_int_int_int_Array1_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jobject from) {
    Order o{ Order::COPY };
    o.from = (const int32_t *) ((jarray) from)->data;
    add(d, w, h, head, o);
}

void PIXELS(grey0_Array1_int_int_int_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jint amount) {
    add(d, w, h, head, { Order::GREY, false, 0, amount });
}

void PIXELS(fade0_Array1_int_Array1_int_int_int_int)(jcontext ctx, jobject d, jobject o, jint from, jint n, jint amount) {
    auto a = (int32_t *) ((jarray) d)->data + from;
    auto b = (const int32_t *) ((jarray) o)->data + from;
    for (int i = 0; i < n; i++) {
        int32_t m = mix(a[i], b[i], amount);
        a[i] = m == a[i] ? b[i] : m;
    }
}

void PIXELS(collect0_Array1_int_int_int_int_Array1_int_int_int)(jcontext ctx, jobject d, jint w, jint h, jint head, jobject onto, jint off, jint stride) {
    orders.clear();
    collector = (int32_t *) ((jarray) d)->data;
    collecting = { onto ? (int32_t *) ((jarray) onto)->data + off : (int32_t *) collector, w, h, head, 0, h + head, stride };
}

void PIXELS(finish0)(jcontext ctx) {
    drawAll();
    collector = nullptr;
}

}
