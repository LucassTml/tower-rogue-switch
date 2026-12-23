// The drawing behind java.awt.Graphics2D: solid and gradient fills, strokes, images and text, all in software.
#include "java/awt/Gfx.h"
#include "java/lang/String.h"
#include "javax/imageio/ImageIO.h"

#include <ft2build.h>
#include FT_FREETYPE_H
#include FT_OUTLINE_H
#include <hb.h>
#include <hb-ot.h>
#include <png.h>

#include <cmath>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>
#include "pool.h"

namespace {

using u32 = uint32_t;
using u8 = uint8_t;

template<typename T> T *items(jobject array) { return array ? (T *) ((jarray) array)->data : nullptr; }

constexpr int ATOP = 10;

struct Target {
    u32 *p;
    int stride;
    bool opaque;
    u32 *row(int y) const { return p + (ptrdiff_t) y * stride; }
};

struct Clip {
    int x0, y0, x1, y1;
    const u8 *mask;
    int mx, my, mw;
    Clip(jobject r, jobject m) {
        auto v = items<jint>(r);
        x0 = v[0], y0 = v[1], x1 = v[2], y1 = v[3], mx = v[4], my = v[5], mw = v[6];
        mask = items<u8>(m);
    }
    const u8 *row(int x, int y) const { return mask ? mask + (ptrdiff_t) (y - my) * mw + (x - mx) : nullptr; }
};

inline u32 div255(u32 v) { return (v + 128 + ((v + 128) >> 8)) >> 8; }

/// s over d with weight a (0 to 255); only the colour, two channels at a time.
__attribute__((always_inline)) inline u32 mix(u32 d, u32 s, u32 a) {
    u32 b = 255 - a;
    u32 rb = (s & 0xFF00FF) * a + (d & 0xFF00FF) * b + 0x800080, g = (s >> 8 & 0xFF) * a + (d >> 8 & 0xFF) * b + 0x80;
    rb = (rb + (rb >> 8 & 0xFF00FF)) >> 8 & 0xFF00FF;
    g = (g + (g >> 8)) & 0xFF00;
    return rb | g;
}

/// One pixel onto an image with its own alpha.
inline u32 blendAlpha(u32 d, u32 s, u32 a, int rule) {
    u32 da = d >> 24;
    if (rule == ATOP) return (d & 0xFF000000) | mix(d, s, a);
    if (da == 0 || a == 255) return a << 24 | (s & 0xFFFFFF);
    if (da == 255) return 0xFF000000 | mix(d, s, a);
    if (a == 0) return d;
    u32 rest = div255(da * (255 - a)), out = a + rest, v = out << 24;
    for (int k = 0; k < 24; k += 8) v |= (((s >> k & 255) * a + (d >> k & 255) * rest + out / 2) / out) << k;
    return v;
}

void fill(u32 *d, int n, u32 c, bool opaque, int rule, const u8 *mask) {
    u32 a = c >> 24;
    if (mask) {
        for (int i = 0; i < n; i++)
            if (mask[i]) d[i] = opaque ? 0xFF000000 | mix(d[i], c, a) : blendAlpha(d[i], c, a, rule);
    } else if (a == 255 && (opaque || rule != ATOP)) {
        for (int i = 0; i < n; i++) d[i] = c;
    } else if (opaque) {
        for (int i = 0; i < n; i++) d[i] = 0xFF000000 | mix(d[i], c, a);
    } else {
        for (int i = 0; i < n; i++) d[i] = blendAlpha(d[i], c, a, rule);
    }
}

/// Colours s with their own alpha, times alpha, times the coverage if there is one.
void blendRow(u32 *__restrict d, const u32 *__restrict s, int n, bool opaque, int rule, u32 alpha, const u8 *mask, const u8 *__restrict cover) {
    if (opaque && !mask) {
        // Without branches the compiler does several pixels at once; weights 0 and 255 come out exact
        if (cover) for (int i = 0; i < n; i++) d[i] = 0xFF000000 | mix(d[i], s[i], div255(div255((s[i] >> 24) * alpha) * cover[i]));
        else if (alpha != 255) for (int i = 0; i < n; i++) d[i] = 0xFF000000 | mix(d[i], s[i], div255((s[i] >> 24) * alpha));
        else for (int i = 0; i < n; i++) d[i] = 0xFF000000 | mix(d[i], s[i], s[i] >> 24);
        return;
    }
    for (int i = 0; i < n; i++) {
        if (mask && !mask[i]) continue;
        u32 a = s[i] >> 24;
        if (alpha != 255) a = div255(a * alpha);
        if (cover) a = div255(a * cover[i]);
        if (a == 0) continue;
        if (opaque) d[i] = a == 255 ? 0xFF000000 | s[i] : 0xFF000000 | mix(d[i], s[i], a);
        else d[i] = blendAlpha(d[i], s[i], a, rule);
    }
}

// ---- paths

struct Point { double x, y; };

struct Edge { double x0, y0, x1, y1; int dir; };

struct Matrix {
    double a, b, c, d, e, f;
    explicit Matrix(const double *t) : a(t[0]), b(t[1]), c(t[2]), d(t[3]), e(t[4]), f(t[5]) {}
    Point at(double x, double y) const { return { a * x + c * y + e, b * x + d * y + f }; }
    Point at(Point p) const { return at(p.x, p.y); }
    double size() const { return std::sqrt(std::abs(a * d - b * c)); }
};

struct Contour { std::vector<Point> p; bool closed; };

/// Straight lines for a path. scale says how large a unit is on screen, to choose how fine curves become.
void flatten(const u8 *kinds, int n, const double *v, const Matrix *m, double scale, std::vector<Contour> &out) {
    Point at{}, start{};
    auto map = [&](const double *q) { return m ? m->at(q[0], q[1]) : Point{ q[0], q[1] }; };
    auto begin = [&](Point p) {
        out.push_back({ { p }, false });
        start = at = p;
    };
    bool open = false;
    for (int i = 0; i < n; i++) {
        int kind = kinds[i];
        if (kind == 0) {
            begin(map(v));
            open = true;
            v += 2;
            continue;
        }
        if (kind == 4) {
            if (open) out.back().closed = true;
            at = start;
            open = false;
            continue;
        }
        if (!open) {
            begin(start);
            open = true;
        }
        auto &line = out.back().p;
        if (kind == 1) {
            at = map(v);
            line.push_back(at);
            v += 2;
        } else if (kind == 2) {
            Point c = map(v), e = map(v + 2);
            double bend = std::hypot(at.x - 2 * c.x + e.x, at.y - 2 * c.y + e.y) * scale;
            int k = std::clamp((int) std::ceil(std::sqrt(bend * 2)), 1, 64);
            for (int j = 1; j <= k; j++) {
                double t = (double) j / k, u = 1 - t;
                line.push_back({ u * u * at.x + 2 * u * t * c.x + t * t * e.x, u * u * at.y + 2 * u * t * c.y + t * t * e.y });
            }
            at = e;
            v += 4;
        } else {
            Point c = map(v), d = map(v + 2), e = map(v + 4);
            double bend = std::max(std::hypot(at.x - 2 * c.x + d.x, at.y - 2 * c.y + d.y), std::hypot(c.x - 2 * d.x + e.x, c.y - 2 * d.y + e.y)) * scale;
            int k = std::clamp((int) std::ceil(std::sqrt(bend * 6)), 1, 96);
            for (int j = 1; j <= k; j++) {
                double t = (double) j / k, u = 1 - t, p = u * u * u, q = 3 * u * u * t, r = 3 * u * t * t, w = t * t * t;
                line.push_back({ p * at.x + q * c.x + r * d.x + w * e.x, p * at.y + q * c.y + r * d.y + w * e.y });
            }
            at = e;
            v += 6;
        }
    }
}

void addEdge(std::vector<Edge> &edges, Point a, Point b, int sign) {
    if (a.y == b.y || !std::isfinite(a.x + a.y + b.x + b.y)) return;
    if (a.y < b.y) edges.push_back({ a.x, a.y, b.x, b.y, sign });
    else edges.push_back({ b.x, b.y, a.x, a.y, -sign });
}

/// A closed outline that always winds the same way, so overlapping parts of a stroke add up instead of cancelling.
void addPart(std::vector<Edge> &edges, const Point *p, int n) {
    double area = 0;
    for (int i = 0; i < n; i++) {
        Point a = p[i], b = p[(i + 1) % n];
        area += a.x * b.y - b.x * a.y;
    }
    for (int i = 0; i < n; i++) addEdge(edges, p[i], p[(i + 1) % n], area < 0 ? -1 : 1);
}

struct Pen {
    const Matrix &m;
    std::vector<Edge> &edges;
    double r;
    int cap, join;
    double miter;
    int round;

    Pen(const Matrix &m, std::vector<Edge> &edges, double width, int cap, int join, double miter)
            : m(m), edges(edges), r(width / 2), cap(cap), join(join), miter(miter) {
        round = std::clamp((int) std::ceil(3.2 * std::sqrt(r * m.size()) + 4), 6, 64);
    }

    void part(std::initializer_list<Point> user) {
        Point q[4];
        int n = 0;
        for (auto p : user) q[n++] = m.at(p);
        addPart(edges, q, n);
    }

    void dot(Point c) {
        Point q[64];
        for (int i = 0; i < round; i++) {
            double a = 2 * M_PI * i / round;
            q[i] = m.at(c.x + std::cos(a) * r, c.y + std::sin(a) * r);
        }
        addPart(edges, q, round);
    }

    void segment(Point a, Point b, bool capA, bool capB) {
        double dx = b.x - a.x, dy = b.y - a.y, len = std::hypot(dx, dy);
        if (len == 0) return;
        dx *= r / len, dy *= r / len;
        if (cap == 2 && capA) a.x -= dx, a.y -= dy;
        if (cap == 2 && capB) b.x += dx, b.y += dy;
        part({ { a.x - dy, a.y + dx }, { b.x - dy, b.y + dx }, { b.x + dy, b.y - dx }, { a.x + dy, a.y - dx } });
        if (cap == 1 && capA) dot(a);
        if (cap == 1 && capB) dot(b);
    }

    void corner(Point a, Point b, Point c) {
        double ux = b.x - a.x, uy = b.y - a.y, vx = c.x - b.x, vy = c.y - b.y, lu = std::hypot(ux, uy), lv = std::hypot(vx, vy);
        if (lu == 0 || lv == 0) return;
        ux /= lu, uy /= lu, vx /= lv, vy /= lv;
        double turn = ux * vy - uy * vx, along = ux * vx + uy * vy;
        if (std::abs(turn) < 1e-6 && along > 0) return;
        if (join == 1 && along < 0.97) {
            dot(b);
            return;
        }
        double s = turn > 0 ? 1 : -1;
        Point p{ b.x + s * uy * r, b.y - s * ux * r }, q{ b.x + s * vy * r, b.y - s * vx * r };
        double half = std::sqrt(std::max(0.0, (1 + along) / 2)); // cosine of half the turn
        if (join == 0 && half > 1e-6 && 1 / half <= miter) {
            double k = r / half, nx = p.x + q.x - 2 * b.x, ny = p.y + q.y - 2 * b.y, l = std::hypot(nx, ny);
            if (l > 0) {
                part({ b, p, { b.x + nx / l * k, b.y + ny / l * k }, q });
                return;
            }
        }
        part({ b, p, q });
    }

    void line(const std::vector<Point> &p, bool closed) {
        int n = (int) p.size();
        for (int i = 0; i + 1 < n; i++) {
            segment(p[i], p[i + 1], i == 0 && !closed, i + 2 == n && !closed);
            if (i > 0) corner(p[i - 1], p[i], p[i + 1]);
        }
        if (closed && n > 2) corner(p[n - 2], p[0], p[1]);
    }
};

void stroke(std::vector<Contour> &lines, Pen &pen, const float *dash, int dashes) {
    for (auto &c : lines) {
        std::vector<Point> p;
        for (auto q : c.p)
            if (p.empty() || q.x != p.back().x || q.y != p.back().y) p.push_back(q);
        if (c.closed && p.size() > 1 && (p.front().x != p.back().x || p.front().y != p.back().y)) p.push_back(p.front());
        if (p.size() == 1) {
            if (pen.cap == 1) pen.dot(p[0]);
            else if (pen.cap == 2) pen.part({ { p[0].x - pen.r, p[0].y - pen.r }, { p[0].x + pen.r, p[0].y - pen.r }, { p[0].x + pen.r, p[0].y + pen.r }, { p[0].x - pen.r, p[0].y + pen.r } });
            continue;
        }
        if (!dashes) {
            pen.line(p, c.closed);
            continue;
        }
        std::vector<Point> piece{ p[0] };
        int k = 0;
        double left = dash[0];
        bool on = true;
        for (size_t i = 0; i + 1 < p.size(); i++) {
            Point a = p[i], b = p[i + 1];
            double len = std::hypot(b.x - a.x, b.y - a.y), done = 0;
            while (len - done > left) {
                done += left;
                Point q{ a.x + (b.x - a.x) * done / len, a.y + (b.y - a.y) * done / len };
                piece.push_back(q);
                if (on) pen.line(piece, false);
                piece = { q };
                on = !on;
                k = (k + 1) % dashes;
                left = std::max(0.01f, dash[k]);
            }
            left -= len - done;
            piece.push_back(b);
        }
        if (on && piece.size() > 1) pen.line(piece, false);
    }
}

/// Calls row(y, from, to, coverage) for every pixel row the edges touch; coverage starts at x = from.
template<typename F>
void raster(std::vector<Edge> &edges, int x0, int y0, int x1, int y1, bool smooth, bool evenOdd, F row) {
    if (edges.empty() || x0 >= x1 || y0 >= y1) return;
    std::sort(edges.begin(), edges.end(), [](const Edge &a, const Edge &b) { return a.y0 < b.y0; });
    double bottom = 0;
    for (auto &e : edges) bottom = std::max(bottom, e.y1);
    int top = std::max(y0, (int) std::floor(std::max(-1e6, edges[0].y0))), end = std::min(y1, (int) std::ceil(std::min(1e6, bottom)));
    int subs = smooth ? 8 : 1, w = x1 - x0;
    static thread_local std::vector<int> delta;
    static thread_local std::vector<u8> cover;
    static thread_local std::vector<std::pair<double, int>> cross;
    static thread_local std::vector<int> active;
    if ((int) delta.size() < w + 2) delta.assign(w + 2, 0);
    cover.resize(w + 1);
    active.clear();
    size_t next = 0;
    int unit = 65536 / subs;
    for (int y = top; y < end; y++) {
        while (next < edges.size() && edges[next].y0 < y + 1) active.push_back((int) next++);
        std::erase_if(active, [&](int i) { return edges[i].y1 <= y; });
        if (active.empty()) continue;
        int from = w, to = 0;
        for (int s = 0; s < subs; s++) {
            double sy = y + (s + 0.5) / subs;
            cross.clear();
            for (int i : active) {
                auto &e = edges[i];
                if (sy < e.y0 || sy >= e.y1) continue;
                cross.emplace_back(e.x0 + (sy - e.y0) * (e.x1 - e.x0) / (e.y1 - e.y0), e.dir);
            }
            if (cross.size() < 2) continue;
            if (cross.size() == 2) {
                if (cross[1].first < cross[0].first) std::swap(cross[0], cross[1]);
            } else std::sort(cross.begin(), cross.end(), [](auto &a, auto &b) { return a.first < b.first; });
            int wind = 0;
            double open = 0;
            for (auto &c : cross) {
                bool before = evenOdd ? wind & 1 : wind != 0;
                wind += evenOdd ? 1 : c.second;
                bool after = evenOdd ? wind & 1 : wind != 0;
                if (!before && after) open = c.first;
                else if (before && !after) {
                    double a = std::clamp(open - x0, 0.0, (double) w), b = std::clamp(c.first - x0, 0.0, (double) w);
                    if (b <= a) continue;
                    if (smooth) {
                        int fa = (int) (a * 256 + 0.5), fb = (int) (b * 256 + 0.5), ia = fa >> 8, ib = fb >> 8;
                        fa = (fa & 255) * (unit / 256), fb = (fb & 255) * (unit / 256);
                        delta[ia] += unit - fa, delta[ia + 1] += fa;
                        delta[ib] -= unit - fb, delta[ib + 1] -= fb;
                        from = std::min(from, ia), to = std::max(to, std::min(w, ib + 1));
                    } else {
                        int ia = (int) std::ceil(a - 0.5), ib = (int) std::ceil(b - 0.5);
                        if (ia >= ib) continue;
                        delta[ia] += unit, delta[ib] -= unit;
                        from = std::min(from, ia), to = std::max(to, ib);
                    }
                }
            }
        }
        if (from >= to) continue;
        int sum = 0;
        for (int i = from; i < to; i++) {
            sum += delta[i];
            delta[i] = 0;
            cover[i] = (u8) ((sum * 255 + 32768) >> 16);
        }
        delta[to] = delta[to + 1] = 0;
        row(y, x0 + from, x0 + to, cover.data() + from);
    }
}

void fillCovered(const Target &t, const Clip &c, int y, int x0, int x1, const u8 *cover, u32 color, int rule) {
    u32 *d = t.row(y);
    const u8 *mask = c.row(x0, y);
    u32 a = color >> 24;
    for (int x = x0; x < x1;) {
        int i = x - x0;
        if (cover[i] == 255 && !mask) {
            int e = x;
            while (e < x1 && cover[e - x0] == 255) e++;
            fill(d + x, e - x, color, t.opaque, rule, nullptr);
            x = e;
            continue;
        }
        u32 v = div255(a * cover[i]);
        if (v && (!mask || mask[i])) d[x] = t.opaque ? 0xFF000000 | mix(d[x], color, v) : blendAlpha(d[x], color, v, rule);
        x++;
    }
}

/// Colours of one row of a gradient.
struct Shade {
    const u32 *table;
    bool radial;
    double ux, uy, u0; // linear: position = ux * x + uy * y + u0
    double a, b, c, d, e, f, cx, cy, r;

    Shade(const double *at, int n, const jint *colors, const Matrix &m) : table((const u32 *) colors), radial(n == 3) {
        double det = m.a * m.d - m.b * m.c;
        if (det == 0) det = 1;
        a = m.d / det, b = -m.b / det, c = -m.c / det, d = m.a / det;
        e = -(a * m.e + c * m.f), f = -(b * m.e + d * m.f);
        if (radial) {
            cx = at[0], cy = at[1], r = at[2];
        } else {
            double dx = at[2] - at[0], dy = at[3] - at[1], l = dx * dx + dy * dy;
            if (l == 0) l = 1;
            ux = (a * dx + b * dy) / l, uy = (c * dx + d * dy) / l;
            u0 = ((e - at[0]) * dx + (f - at[1]) * dy) / l;
        }
    }

    void row(int y, int x0, int n, u32 *out) const {
        double py = y + 0.5, px = x0 + 0.5;
        if (radial) {
            float x = (float) ((a * px + c * py + e - cx) / r * 255), v = (float) ((b * px + d * py + f - cy) / r * 255), sx = (float) (a / r * 255), sv = (float) (b / r * 255);
            for (int i = 0; i < n; i++) {
                float qx = x + sx * (float) i, qv = v + sv * (float) i;
                out[i] = table[(int) std::min(255.0f, std::sqrt(qx * qx + qv * qv) + 0.5f)];
            }
        } else {
            float u = (float) ((ux * px + uy * py + u0) * 255), s = (float) (ux * 255);
            if (s == 0) {
                u32 one = table[(int) std::clamp(u + 0.5f, 0.0f, 255.0f)];
                for (int i = 0; i < n; i++) out[i] = one;
            } else for (int i = 0; i < n; i++) out[i] = table[(int) std::clamp(u + s * (float) i + 0.5f, 0.0f, 255.0f)];
        }
    }
};

void paintEdges(std::vector<Edge> &edges, const Target &t, const Clip &c, bool smooth, bool evenOdd, u32 color, int rule, const Shade *shade, u32 alpha) {
    static thread_local std::vector<u32> line;
    raster(edges, c.x0, c.y0, c.x1, c.y1, smooth, evenOdd, [&](int y, int x0, int x1, const u8 *cover) {
        if (!shade) {
            fillCovered(t, c, y, x0, x1, cover, color, rule);
            return;
        }
        line.resize(x1 - x0);
        shade->row(y, x0, x1 - x0, line.data());
        blendRow(t.row(y) + x0, line.data(), x1 - x0, t.opaque, rule, alpha, c.row(x0, y), cover);
    });
}

// ---- images

struct Picture {
    const u32 *p;
    int stride;
    bool opaque;
    int x0, y0, x1, y1;
    u32 get(int x, int y) const { return p[(ptrdiff_t) y * stride + x] | (opaque ? 0xFF000000 : 0); }

    /// Between four pixels, weighted by alpha; u and v are in pixels with whole numbers at the centres.
    u32 between(double u, double v) const {
        int x = (int) std::floor(u), y = (int) std::floor(v), fx = (int) ((u - x) * 256), fy = (int) ((v - y) * 256);
        int xa = std::clamp(x, x0, x1 - 1), xb = std::clamp(x + 1, x0, x1 - 1), ya = std::clamp(y, y0, y1 - 1), yb = std::clamp(y + 1, y0, y1 - 1);
        u32 q[4] = { get(xa, ya), get(xb, ya), get(xa, yb), get(xb, yb) };
        if (q[0] == q[1] && q[0] == q[2] && q[0] == q[3]) return q[0];
        u32 w[4] = { (u32) ((256 - fx) * (256 - fy)), (u32) (fx * (256 - fy)), (u32) ((256 - fx) * fy), (u32) (fx * fy) };
        if ((q[0] & q[1] & q[2] & q[3]) >= 0xFF000000) {
            u32 r = 32768, g = 32768, b = 32768; // All opaque: the same without dividing
            for (int i = 0; i < 4; i++) r += w[i] * (q[i] >> 16 & 255), g += w[i] * (q[i] >> 8 & 255), b += w[i] * (q[i] & 255);
            return 0xFF000000 | r >> 16 << 16 | g >> 16 << 8 | b >> 16;
        }
        uint64_t a = 0, r = 0, g = 0, b = 0;
        for (int i = 0; i < 4; i++) {
            uint64_t k = (uint64_t) w[i] * (q[i] >> 24);
            a += k, r += k * (q[i] >> 16 & 255), g += k * (q[i] >> 8 & 255), b += k * (q[i] & 255);
        }
        if (a == 0) return 0;
        return (u32) ((a + 32768) >> 16) << 24 | (u32) ((r + a / 2) / a) << 16 | (u32) ((g + a / 2) / a) << 8 | (u32) ((b + a / 2) / a);
    }
};

/// Smooth enlarging of a picture without transparency: Picture::between for a whole row at once, with the same result.
struct Enlarger {
    const Picture &s;
    int n;
    std::vector<int> xa, xb;
    std::vector<u32> fx;
    struct Row { int y = -1; std::vector<u32> rb, g; } rows[2]; // Source rows, already blended sideways

    Enlarger(const Picture &s, const Matrix &m, int x0, int n) : s(s), n(n), xa(n), xb(n), fx(n) {
        for (int i = 0; i < n; i++) {
            double u = (x0 + i + 0.5 - m.e) / m.a - 0.5;
            int x = (int) std::floor(u);
            fx[i] = (u32) ((u - x) * 256);
            xa[i] = std::clamp(x, s.x0, s.x1 - 1), xb[i] = std::clamp(x + 1, s.x0, s.x1 - 1);
        }
        for (auto &r : rows) r.rb.resize(n), r.g.resize(n);
    }

    const Row &row(int y, int other) {
        for (auto &r : rows) if (r.y == y) return r;
        auto &r = rows[0].y == other ? rows[1] : rows[0];
        r.y = y;
        auto p = s.p + (ptrdiff_t) y * s.stride;
        for (int i = 0; i < n; i++) {
            u32 a = p[xa[i]], b = p[xb[i]], f = fx[i];
            r.rb[i] = (a & 0xFF00FF) * (256 - f) + (b & 0xFF00FF) * f;
            r.g[i] = (a >> 8 & 255) * (256 - f) + (b >> 8 & 255) * f;
        }
        return r;
    }

    void line(double v, u32 *__restrict out) {
        int y = (int) std::floor(v);
        u32 f = (u32) ((v - y) * 256), e = 256 - f;
        int ya = std::clamp(y, s.y0, s.y1 - 1), yb = std::clamp(y + 1, s.y0, s.y1 - 1);
        auto &a = row(ya, yb), &b = row(yb, ya);
        const u32 *__restrict p = a.rb.data(), *__restrict q = b.rb.data(), *__restrict g = a.g.data(), *__restrict h = b.g.data();
        for (int i = 0; i < n; i++) {
            u32 red = ((p[i] >> 16) * e + (q[i] >> 16) * f + 32768) & 0xFF0000, green = (g[i] * e + h[i] * f + 32768) >> 16, blue = ((p[i] & 0xFFFF) * e + (q[i] & 0xFFFF) * f + 32768) >> 16;
            out[i] = 0xFF000000 | red | green << 8 | blue;
        }
    }
};

void image(const Target &t, const Clip &c, const Picture &s, const Matrix &m, bool bilinear, u32 alpha, int rule) {
    static thread_local std::vector<u32> line;
    static thread_local std::vector<int> column;
    auto edge = [](double v) { return (int) std::ceil(std::clamp(v, -1e6, 1e6) - 0.5); };
    if (m.b == 0 && m.c == 0) {
        if (m.a == 0 || m.d == 0) return;
        double ax = m.a * s.x0 + m.e, bx = m.a * s.x1 + m.e, ay = m.d * s.y0 + m.f, by = m.d * s.y1 + m.f;
        int x0 = std::max(c.x0, edge(std::min(ax, bx))), x1 = std::min(c.x1, edge(std::max(ax, bx)));
        int y0 = std::max(c.y0, edge(std::min(ay, by))), y1 = std::min(c.y1, edge(std::max(ay, by)));
        if (x0 >= x1 || y0 >= y1) return;
        int n = x1 - x0;
        bool whole = m.a == 1 && m.d == 1 && (!bilinear || (m.e == std::rint(m.e) && m.f == std::rint(m.f)));
        if (whole) {
            int ox = (int) std::floor(x0 + 0.5 - m.e), oy = (int) std::floor(y0 + 0.5 - m.f);
            if (s.opaque && alpha == 255 && !c.mask && (t.opaque || rule != ATOP) && (long) n * (y1 - y0) > 40000) {
                inParallel(6, [&](int k) {
                    for (int y = y0 + (y1 - y0) * k / 6, end = y0 + (y1 - y0) * (k + 1) / 6; y < end; y++) {
                        const u32 *from = s.p + (ptrdiff_t) (oy + y - y0) * s.stride + ox;
                        u32 *d = t.row(y) + x0;
                        for (int i = 0; i < n; i++) d[i] = from[i] | 0xFF000000;
                    }
                });
                return;
            }
            for (int y = y0; y < y1; y++) {
                const u32 *from = s.p + (ptrdiff_t) (oy + y - y0) * s.stride + ox;
                u32 *d = t.row(y) + x0;
                if (s.opaque) {
                    if (alpha == 255 && !c.mask && (t.opaque || rule != ATOP)) {
                        for (int i = 0; i < n; i++) d[i] = from[i] | 0xFF000000;
                        continue;
                    }
                    line.resize(n);
                    for (int i = 0; i < n; i++) line[i] = from[i] | 0xFF000000;
                    from = line.data();
                }
                blendRow(d, from, n, t.opaque, rule, alpha, c.row(x0, y), nullptr);
            }
            return;
        }
        line.resize(n);
        if (!bilinear) {
            column.resize(n);
            for (int i = 0; i < n; i++) column[i] = std::clamp((int) std::floor((x0 + i + 0.5 - m.e) / m.a), s.x0, s.x1 - 1);
            bool plain = alpha == 255 && !c.mask && (t.opaque || rule != ATOP);
            int bands = (long) n * (y1 - y0) > 40000 ? 6 : 1;
            const int *at = column.data();
            // Twice the size, like all art: the pixel that starts at i is seen twice
            int whole = 0;
            if (m.a == 2) while (whole + 2 <= n && at[whole] == at[whole + 1] && at[whole] == at[0] + whole / 2) whole += 2;
            inParallel(bands, [&](int k) {
                static thread_local std::vector<u32> own;
                own.resize(n);
                u32 *__restrict out = own.data();
                int last = -1, a = 0, b = 0; // From a to b nothing shines through, so most of a panel is only copied
                for (int y = y0 + (y1 - y0) * k / bands, end = y0 + (y1 - y0) * (k + 1) / bands; y < end; y++) {
                    int v = std::clamp((int) std::floor((y + 0.5 - m.f) / m.d), s.y0, s.y1 - 1);
                    if (v != last) {
                        const u32 *__restrict from = s.p + (ptrdiff_t) v * s.stride;
                        u32 add = s.opaque ? 0xFF000000 : 0;
                        const u32 *pair = from + at[0];
                        for (int i = 0; i < whole / 2; i++) out[2 * i] = out[2 * i + 1] = pair[i] | add;
                        for (int i = whole; i < n; i++) out[i] = from[at[i]] | add;
                        last = v;
                        a = 0, b = n;
                        if (!plain) b = 0;
                        else if (!s.opaque) {
                            while (a < n && out[a] < 0xFF000000) a++;
                            for (b = a; b < n && out[b] >= 0xFF000000;) b++;
                            if (b - a < 16) a = b = 0;
                        }
                    }
                    u32 *d = t.row(y) + x0;
                    if (a > 0) blendRow(d, out, a, t.opaque, rule, alpha, c.row(x0, y), nullptr);
                    if (b > a) memcpy(d + a, out + a, (size_t) (b - a) * 4);
                    if (b < n) blendRow(d + b, out + b, n - b, t.opaque, rule, alpha, c.row(x0 + b, y), nullptr);
                }
            });
            return;
        }
        if (s.opaque && n > 32) {
            bool direct = alpha == 255 && !c.mask && (t.opaque || rule != ATOP);
            int bands = (long) n * (y1 - y0) > 60000 ? 8 : 1;
            inParallel(bands, [&](int k) {
                Enlarger e(s, m, x0, n);
                std::vector<u32> own(direct ? 0 : n);
                for (int y = y0 + (y1 - y0) * k / bands, end = y0 + (y1 - y0) * (k + 1) / bands; y < end; y++) {
                    e.line((y + 0.5 - m.f) / m.d - 0.5, direct ? t.row(y) + x0 : own.data());
                    if (!direct) blendRow(t.row(y) + x0, own.data(), n, t.opaque, rule, alpha, c.row(x0, y), nullptr);
                }
            });
            return;
        }
        for (int y = y0; y < y1; y++) {
            double v = (y + 0.5 - m.f) / m.d - 0.5;
            for (int i = 0; i < n; i++) line[i] = s.between((x0 + i + 0.5 - m.e) / m.a - 0.5, v);
            blendRow(t.row(y) + x0, line.data(), n, t.opaque, rule, alpha, c.row(x0, y), nullptr);
        }
        return;
    }
    double det = m.a * m.d - m.b * m.c;
    if (std::abs(det) < 1e-9) return;
    double a = m.d / det, b = -m.b / det, cc = -m.c / det, d = m.a / det;
    Point corner[4] = { m.at(s.x0, s.y0), m.at(s.x1, s.y0), m.at(s.x1, s.y1), m.at(s.x0, s.y1) };
    std::vector<Edge> edges;
    addPart(edges, corner, 4);
    raster(edges, c.x0, c.y0, c.x1, c.y1, false, false, [&](int y, int x0, int x1, const u8 *cover) {
        int n = x1 - x0;
        line.resize(n);
        for (int i = 0; i < n; i++) {
            double px = x0 + i + 0.5 - m.e, py = y + 0.5 - m.f, u = a * px + cc * py, v = b * px + d * py;
            line[i] = bilinear ? s.between(u - 0.5, v - 0.5)
                    : s.get(std::clamp((int) std::floor(u), s.x0, s.x1 - 1), std::clamp((int) std::floor(v), s.y0, s.y1 - 1));
        }
        blendRow(t.row(y) + x0, line.data(), n, t.opaque, rule, alpha, c.row(x0, y), cover);
    });
}

// ---- text

struct Glyph {
    int left, top, w, h;
    std::vector<u8> cover;
};

struct Placed {
    u32 glyph;
    float advance, kern, dx, dy; // in font units
};

struct Typeface {
    std::vector<u8> file;
    FT_Face face{};
    hb_font_t *shaper{};
    std::string name;
    std::unordered_map<uint64_t, Glyph> glyphs;
    std::unordered_map<std::u16string, std::vector<Placed>> runs[2];
};

std::mutex fontLock;
std::vector<std::unique_ptr<Typeface>> fonts;
FT_Library library;

const std::vector<Placed> &shape(Typeface &f, bool kern, const char16_t *s, int n) {
    auto &runs = f.runs[kern];
    std::u16string key(s, n);
    auto it = runs.find(key);
    if (it != runs.end()) return it->second;
    if (runs.size() > 3000) runs.clear();
    auto buffer = hb_buffer_create();
    hb_buffer_add_utf16(buffer, (const uint16_t *) s, n, 0, n);
    hb_buffer_set_direction(buffer, HB_DIRECTION_LTR);
    hb_buffer_guess_segment_properties(buffer);
    hb_feature_t features[] = { { HB_TAG('k', 'e', 'r', 'n'), kern, 0, (unsigned) -1 }, { HB_TAG('l', 'i', 'g', 'a'), 0, 0, (unsigned) -1 } };
    hb_shape(f.shaper, buffer, features, 2);
    unsigned count;
    auto info = hb_buffer_get_glyph_infos(buffer, &count);
    auto pos = hb_buffer_get_glyph_positions(buffer, &count);
    std::vector<Placed> out;
    for (unsigned i = 0; i < count; i++) {
        auto plain = hb_font_get_glyph_h_advance(f.shaper, info[i].codepoint);
        // Combining marks have no width of their own
        out.push_back({ info[i].codepoint, (float) (pos[i].x_advance == 0 ? 0 : plain), (float) (pos[i].x_advance == 0 ? 0 : pos[i].x_advance - plain),
                (float) pos[i].x_offset, (float) pos[i].y_offset });
    }
    hb_buffer_destroy(buffer);
    return runs[key] = std::move(out);
}

double step(const Typeface &f, const Placed &p, float size, float tracking, bool fractional) {
    double unit = (double) size / f.face->units_per_EM, w = p.advance * unit;
    return (fractional ? w : std::floor(w + 0.5)) + p.kern * unit + tracking * size;
}

const Glyph &render(Typeface &f, u32 id, float pixels, bool smooth, int quarter) {
    u32 size = (u32) std::lround(pixels * 64);
    uint64_t key = (uint64_t) id | (uint64_t) size << 20 | (uint64_t) quarter << 44 | (uint64_t) smooth << 47;
    auto it = f.glyphs.find(key);
    if (it != f.glyphs.end()) return it->second;
    if (f.glyphs.size() > 6000) f.glyphs.clear();
    auto &g = f.glyphs[key];
    g = {};
    FT_Set_Char_Size(f.face, 0, size, 72, 72);
    if (FT_Load_Glyph(f.face, id, FT_LOAD_NO_BITMAP | FT_LOAD_NO_HINTING) || f.face->glyph->format != FT_GLYPH_FORMAT_OUTLINE) return g;
    if (quarter) FT_Outline_Translate(&f.face->glyph->outline, quarter * 16, 0);
    if (FT_Render_Glyph(f.face->glyph, smooth ? FT_RENDER_MODE_NORMAL : FT_RENDER_MODE_MONO)) return g;
    auto &b = f.face->glyph->bitmap;
    g.left = f.face->glyph->bitmap_left, g.top = f.face->glyph->bitmap_top;
    g.w = (int) b.width, g.h = (int) b.rows;
    g.cover.resize((size_t) g.w * g.h);
    for (int y = 0; y < g.h; y++)
        for (int x = 0; x < g.w; x++)
            g.cover[(size_t) y * g.w + x] = smooth ? b.buffer[y * b.pitch + x] : (b.buffer[y * b.pitch + x / 8] >> (7 - x % 8) & 1) * 255;
    return g;
}

/// Glyph outlines through any transform, for turned or stretched text.
void outlineText(Typeface &f, const std::vector<Placed> &run, const Target &t, const Clip &c, float size, float tracking, bool fractional, double x, double y,
                 const Matrix &m, u32 color, int rule) {
    std::vector<Edge> edges;
    FT_Set_Char_Size(f.face, 0, 64 * 64, 72, 72);
    double k = size / 4096.0;
    for (auto &p : run) {
        double unit = (double) size / f.face->units_per_EM, gx = x + p.dx * unit, gy = y - p.dy * unit;
        if (!FT_Load_Glyph(f.face, p.glyph, FT_LOAD_NO_BITMAP | FT_LOAD_NO_HINTING)) {
            struct Sink { std::vector<u8> kinds; std::vector<double> v; double x, y, k; } sink{ {}, {}, gx, gy, k };
            FT_Outline_Funcs funcs{};
            funcs.move_to = [](const FT_Vector *a, void *u) { auto &s = *(Sink *) u; if (!s.kinds.empty()) s.kinds.push_back(4); s.kinds.push_back(0); s.v.insert(s.v.end(), { s.x + a->x * s.k, s.y - a->y * s.k }); return 0; };
            funcs.line_to = [](const FT_Vector *a, void *u) { auto &s = *(Sink *) u; s.kinds.push_back(1); s.v.insert(s.v.end(), { s.x + a->x * s.k, s.y - a->y * s.k }); return 0; };
            funcs.conic_to = [](const FT_Vector *a, const FT_Vector *b, void *u) { auto &s = *(Sink *) u; s.kinds.push_back(2); s.v.insert(s.v.end(), { s.x + a->x * s.k, s.y - a->y * s.k, s.x + b->x * s.k, s.y - b->y * s.k }); return 0; };
            funcs.cubic_to = [](const FT_Vector *a, const FT_Vector *b, const FT_Vector *c, void *u) { auto &s = *(Sink *) u; s.kinds.push_back(3); s.v.insert(s.v.end(), { s.x + a->x * s.k, s.y - a->y * s.k, s.x + b->x * s.k, s.y - b->y * s.k, s.x + c->x * s.k, s.y - c->y * s.k }); return 0; };
            FT_Outline_Decompose(&f.face->glyph->outline, &funcs, &sink);
            std::vector<Contour> lines;
            flatten(sink.kinds.data(), (int) sink.kinds.size(), sink.v.data(), &m, 1, lines);
            for (auto &l : lines)
                for (size_t i = 0; i < l.p.size(); i++) addEdge(edges, l.p[i], l.p[(i + 1) % l.p.size()], 1);
        }
        x += step(f, p, size, tracking, fractional);
    }
    paintEdges(edges, t, c, true, false, color, rule, nullptr, 255);
}

}

std::u16string utf16(const char *s, size_t length);

extern "C" {

void SM_java_awt_Gfx_rect_Array1_int_int_int_boolean_int_int_int_int_int_int_Array1_byte_int_int_int(jcontext ctx, jobject d, jint off, jint stride, jbool opaque,
        jint x0, jint y0, jint x1, jint y1, jint argb, jint rule, jobject mask, jint mx, jint my, jint mw) {
    Target t{ items<u32>(d) + off, stride, opaque };
    auto m = items<u8>(mask);
    auto rows = [&](int from, int to) {
        for (int y = from; y < to; y++) fill(t.row(y) + x0, x1 - x0, (u32) argb, opaque, rule, m ? m + (ptrdiff_t) (y - my) * mw + (x0 - mx) : nullptr);
    };
    if ((long) (x1 - x0) * (y1 - y0) > 40000) inParallel(6, [&](int k) { rows(y0 + (y1 - y0) * k / 6, y0 + (y1 - y0) * (k + 1) / 6); });
    else rows(y0, y1);
}

void SM_java_awt_Gfx_path_Array1_int_int_int_boolean_Array1_int_Array1_byte_Array1_byte_int_Array1_double_boolean_Array1_double_boolean_float_int_int_float_Array1_float_int_int_Array1_double_Array1_int_int(
        jcontext ctx, jobject d, jint off, jint stride, jbool opaque, jobject c, jobject mask, jobject kinds, jint n, jobject pts, jbool evenOdd, jobject transform, jbool smooth,
        jfloat width, jint cap, jint join, jfloat miter, jobject dash, jint argb, jint rule, jobject at, jobject colors, jint alpha) {
    static thread_local std::vector<Edge> edges;
    static thread_local std::vector<Contour> lines;
    edges.clear();
    lines.clear();
    Target t{ items<u32>(d) + off, stride, opaque };
    Clip clip(c, mask);
    Matrix m(items<double>(transform));
    if (width < 0) {
        flatten(items<u8>(kinds), n, items<double>(pts), &m, 1, lines);
        for (auto &l : lines)
            for (size_t i = 0; i < l.p.size(); i++) addEdge(edges, l.p[i], l.p[(i + 1) % l.p.size()], 1);
    } else {
        double scale = m.size();
        if (scale == 0) return;
        flatten(items<u8>(kinds), n, items<double>(pts), nullptr, scale, lines);
        Pen pen(m, edges, std::max((double) width, (smooth ? 0.5 : 1) / scale), cap, join, miter);
        stroke(lines, pen, items<float>(dash), dash ? ((jarray) dash)->length : 0);
        evenOdd = false;
    }
    if (at) {
        Shade shade(items<double>(at), ((jarray) at)->length, items<jint>(colors), m);
        paintEdges(edges, t, clip, smooth, evenOdd, 0, rule, &shade, alpha);
    } else paintEdges(edges, t, clip, smooth, evenOdd, (u32) argb, rule, nullptr, 255);
}

jobject SM_java_awt_Gfx_mask_Array1_int_Array1_byte_Array1_byte_int_Array1_double_boolean_Array1_double_R_Array1_byte(jcontext ctx, jobject c, jobject old, jobject kinds, jint n,
        jobject pts, jbool evenOdd, jobject transform) {
    Clip clip(c, old);
    int w = clip.x1 - clip.x0;
    auto out = createArray(ctx, &class_byte, w * (clip.y1 - clip.y0));
    Matrix m(items<double>(transform));
    std::vector<Contour> lines;
    std::vector<Edge> edges;
    flatten(items<u8>(kinds), n, items<double>(pts), &m, 1, lines);
    for (auto &l : lines)
        for (size_t i = 0; i < l.p.size(); i++) addEdge(edges, l.p[i], l.p[(i + 1) % l.p.size()], 1);
    raster(edges, clip.x0, clip.y0, clip.x1, clip.y1, false, evenOdd, [&](int y, int x0, int x1, const u8 *cover) {
        auto to = (u8 *) out->data + (ptrdiff_t) (y - clip.y0) * w + (x0 - clip.x0);
        auto before = clip.row(x0, y);
        for (int i = 0; i < x1 - x0; i++) to[i] = cover[i] && (!before || before[i]);
    });
    return (jobject) out;
}

void SM_java_awt_Gfx_image_Array1_int_int_int_boolean_Array1_int_Array1_byte_Array1_int_int_int_boolean_Array1_int_Array1_double_boolean_int_int(jcontext ctx, jobject d, jint off,
        jint stride, jbool opaque, jobject c, jobject mask, jobject s, jint soff, jint sstride, jbool sopaque, jobject part, jobject transform, jbool bilinear, jint alpha, jint rule) {
    auto r = items<jint>(part);
    image({ items<u32>(d) + off, stride, opaque }, Clip(c, mask), { items<u32>(s) + soff, sstride, sopaque, r[0], r[1], r[2], r[3] }, Matrix(items<double>(transform)), bilinear, alpha, rule);
}

jint SM_java_awt_Gfx_loadFont_Array1_byte_R_int(jcontext ctx, jobject file) {
    std::lock_guard guard(fontLock);
    if (!library && FT_Init_FreeType(&library)) return -1;
    auto f = std::make_unique<Typeface>();
    auto bytes = (jarray) NULL_CHECK(file);
    f->file.assign((u8 *) bytes->data, (u8 *) bytes->data + bytes->length);
    if (FT_New_Memory_Face(library, f->file.data(), (FT_Long) f->file.size(), 0, &f->face)) return -1;
    auto blob = hb_blob_create((const char *) f->file.data(), (unsigned) f->file.size(), HB_MEMORY_MODE_READONLY, nullptr, nullptr);
    auto face = hb_face_create(blob, 0);
    char name[256];
    unsigned size = sizeof(name);
    hb_ot_name_get_utf8(face, HB_OT_NAME_ID_FULL_NAME, hb_language_from_string("en", -1), &size, name);
    f->name = name;
    f->shaper = hb_font_create(face);
    hb_face_destroy(face);
    hb_blob_destroy(blob);
    fonts.push_back(std::move(f));
    return (jint) fonts.size() - 1;
}

jobject SM_java_awt_Gfx_fontName_int_R_java_lang_String(jcontext ctx, jint font) {
    return (jobject) stringFromNative(ctx, fonts[font]->name.c_str());
}

void SM_java_awt_Gfx_metrics_int_float_Array1_float(jcontext ctx, jint font, jfloat size, jobject out) {
    std::lock_guard guard(fontLock);
    auto face = fonts[font]->face;
    items<float>(out)[0] = (float) face->ascender * size / (float) face->units_per_EM;
    items<float>(out)[1] = (float) -face->descender * size / (float) face->units_per_EM;
}

jdouble SM_java_awt_Gfx_advance_int_float_boolean_float_boolean_java_lang_String_R_double(jcontext ctx, jint font, jfloat size, jbool kern, jfloat tracking, jbool fractional, jobject s) {
    auto string = (jstring) NULL_CHECK(s);
    std::lock_guard guard(fontLock);
    auto &f = *fonts[font];
    double w = 0;
    for (auto &p : shape(f, kern, items<char16_t>((jobject) string->F_value), string->F_count)) w += step(f, p, size, tracking, fractional);
    return w;
}

void SM_java_awt_Gfx_text_Array1_int_int_int_boolean_Array1_int_Array1_byte_int_float_boolean_float_boolean_boolean_java_lang_String_double_double_Array1_double_int_int(jcontext ctx,
        jobject d, jint off, jint stride, jbool opaque, jobject c, jobject mask, jint font, jfloat size, jbool kern, jfloat tracking, jbool fractional, jbool smooth, jobject s,
        jdouble x, jdouble y, jobject transform, jint argb, jint rule) {
    auto string = (jstring) NULL_CHECK(s);
    Target t{ items<u32>(d) + off, stride, opaque };
    Clip clip(c, mask);
    Matrix m(items<double>(transform));
    std::lock_guard guard(fontLock);
    auto &f = *fonts[font];
    auto &run = shape(f, kern, items<char16_t>((jobject) string->F_value), string->F_count);
    double pixels = size * m.a;
    if (m.b != 0 || m.c != 0 || m.a != m.d || m.a <= 0 || pixels > 160) {
        outlineText(f, run, t, clip, size, tracking, fractional, x, y, m, (u32) argb, rule);
        return;
    }
    double unit = (double) size / f.face->units_per_EM;
    for (auto &p : run) {
        double gx = (x + p.dx * unit) * m.a + m.e, gy = (y - p.dy * unit) * m.d + m.f;
        x += step(f, p, size, tracking, fractional);
        if (gx > clip.x1 + pixels || gx < clip.x0 - pixels * 3) continue;
        int quarter = 0, px, py = (int) std::floor(gy + 0.5);
        if (smooth && fractional) {
            int q = (int) std::floor(gx * 4 + 0.5);
            px = q >> 2, quarter = q & 3;
        } else px = (int) std::floor(gx + 0.5);
        auto &g = render(f, p.glyph, (float) pixels, smooth, quarter);
        int gx0 = px + g.left, gy0 = py - g.top;
        int x0 = std::max(clip.x0, gx0), x1 = std::min(clip.x1, gx0 + g.w), y0 = std::max(clip.y0, gy0), y1 = std::min(clip.y1, gy0 + g.h);
        if (x0 >= x1) continue;
        for (int row = y0; row < y1; row++) fillCovered(t, clip, row, x0, x1, g.cover.data() + (size_t) (row - gy0) * g.w + (x0 - gx0), (u32) argb, rule);
    }
}

jobject SM_javax_imageio_ImageIO_decode_Array1_byte_Array1_int_R_Array1_int(jcontext ctx, jobject file, jobject size) {
    auto bytes = (jarray) NULL_CHECK(file);
    png_image png{};
    png.version = PNG_IMAGE_VERSION;
    if (!png_image_begin_read_from_memory(&png, bytes->data, bytes->length)) return nullptr;
    png.format = PNG_FORMAT_BGRA;
    if (png.width > 8192 || png.height > 8192) {
        png_image_free(&png);
        return nullptr;
    }
    auto out = createArray(ctx, &class_int, (int) (png.width * png.height));
    if (!png_image_finish_read(&png, nullptr, out->data, 0, nullptr)) return nullptr;
    items<jint>(size)[0] = (jint) png.width;
    items<jint>(size)[1] = (jint) png.height;
    return (jobject) out;
}

jbool SM_javax_imageio_ImageIO_encode_java_lang_String_Array1_int_int_int_int_int_boolean_R_boolean(jcontext ctx, jobject path, jobject d, jint off, jint stride, jint w, jint h, jbool opaque) {
    std::vector<u32> copy((size_t) w * h);
    for (int y = 0; y < h; y++)
        for (int x = 0; x < w; x++) copy[(size_t) y * w + x] = items<u32>(d)[off + y * stride + x] | (opaque ? 0xFF000000 : 0);
    png_image png{};
    png.version = PNG_IMAGE_VERSION;
    png.width = w, png.height = h, png.format = PNG_FORMAT_BGRA;
    return png_image_write_to_file(&png, stringToNative(ctx, (jstring) path), 0, copy.data(), 0, nullptr) != 0;
}

}
