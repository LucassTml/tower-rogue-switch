// HTTPS for the updater. Every address, redirects included, must be one of GitHub's.
#include "io/github/lucasstml/towerrogue/update/Net.h"
#include "java/lang/String.h"
#include "platform.h"

#include <curl/curl.h>
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

#ifdef __SWITCH__
#include <switch.h>
#else
#include <openssl/evp.h>
#endif

namespace {

struct Sink {
    std::string text;
    FILE *file;
    int64_t max, got;
    int64_t *done;
};

size_t receive(char *data, size_t size, size_t n, void *user) {
    auto &s = *(Sink *) user;
    n *= size;
    if (s.got + (int64_t) n > s.max) return 0;
    s.got += (int64_t) n;
    if (s.file) {
        if (fwrite(data, 1, n, s.file) != n) return 0;
        if (s.done) __atomic_store_n(s.done, s.got, __ATOMIC_RELAXED);
    } else s.text.append(data, n);
    return n;
}

bool allowed(const std::string &url) {
    std::unique_ptr<CURLU, decltype(&curl_url_cleanup)> u(curl_url(), curl_url_cleanup);
    if (curl_url_set(u.get(), CURLUPART_URL, url.c_str(), 0)) return false;
    char *part = nullptr;
    auto get = [&](CURLUPart what) {
        std::string s;
        if (!curl_url_get(u.get(), what, &part, 0)) s = part, curl_free(part);
        return s;
    };
    if (get(CURLUPART_SCHEME) != "https" || !get(CURLUPART_USER).empty() || !get(CURLUPART_PORT).empty()) return false;
    auto host = get(CURLUPART_HOST);
    return host == "github.com" || host == "api.github.com" || host.ends_with(".githubusercontent.com");
}

/// The HTTP status, or 0.
long fetch(std::string url, Sink &sink) {
#ifndef __SWITCH__
    // Tests take the files of a pretended release from a folder
    if (auto folder = getenv("UPDATE_FROM")) {
        if (!allowed(url)) return 0;
        FILE *f = fopen((folder + url.substr(url.rfind('/'))).c_str(), "rb");
        if (!f) return 404;
        char part[65536];
        size_t n;
        bool good = true;
        while (good && (n = fread(part, 1, sizeof(part), f)) > 0) good = receive(part, 1, n, &sink) == n, usleep(3000), good = good && !isExiting();
        fclose(f);
        return good ? 200 : 0;
    }
#endif
#ifdef __SWITCH__
    static bool ready = R_SUCCEEDED(socketInitializeDefault());
    if (!ready) return 0;
#endif
    static CURLcode global = curl_global_init(CURL_GLOBAL_DEFAULT);
    if (global) return 0;
    for (int hop = 0; hop < 6; hop++) {
        if (!allowed(url)) return 0;
        std::unique_ptr<CURL, decltype(&curl_easy_cleanup)> c(curl_easy_init(), curl_easy_cleanup);
        curl_easy_setopt(c.get(), CURLOPT_URL, url.c_str());
        curl_easy_setopt(c.get(), CURLOPT_USERAGENT, "TwiceCursed-Switch");
        curl_easy_setopt(c.get(), CURLOPT_SSL_VERIFYPEER, 1L);
        curl_easy_setopt(c.get(), CURLOPT_SSL_VERIFYHOST, 2L);
        curl_easy_setopt(c.get(), CURLOPT_CONNECTTIMEOUT, 15L);
        curl_easy_setopt(c.get(), CURLOPT_LOW_SPEED_LIMIT, 200L);
        curl_easy_setopt(c.get(), CURLOPT_LOW_SPEED_TIME, 30L);
        curl_easy_setopt(c.get(), CURLOPT_NOSIGNAL, 1L);
        // Closing the game ends a download
        curl_easy_setopt(c.get(), CURLOPT_NOPROGRESS, 0L);
        curl_easy_setopt(c.get(), CURLOPT_XFERINFOFUNCTION, +[](void *, curl_off_t, curl_off_t, curl_off_t, curl_off_t) -> int { return isExiting(); });
        curl_easy_setopt(c.get(), CURLOPT_WRITEFUNCTION, receive);
        curl_easy_setopt(c.get(), CURLOPT_WRITEDATA, &sink);
#ifdef __SWITCH__
        curl_easy_setopt(c.get(), CURLOPT_CAINFO, "romfs:/cacert.pem");
#endif
        auto result = curl_easy_perform(c.get());
        if (result) {
            fprintf(stderr, "Download: %s\n", curl_easy_strerror(result));
            return 0;
        }
        long status = 0;
        char *next = nullptr;
        curl_easy_getinfo(c.get(), CURLINFO_RESPONSE_CODE, &status);
        curl_easy_getinfo(c.get(), CURLINFO_REDIRECT_URL, &next);
        if (status < 300 || status >= 400 || !next) return status;
        url = next;
        sink.text.clear();
        sink.got = 0;
        if (sink.file) {
            rewind(sink.file);
            if (ftruncate(fileno(sink.file), 0)) return 0;
        }
    }
    return 0;
}

}

extern "C" {

jobject SM_io_github_lucasstml_towerrogue_update_Net_get_java_lang_String_int_Array1_int_R_Array1_byte(jcontext ctx, jobject url, jint max, jobject status) {
    std::string address = stringToNative(ctx, (jstring) NULL_CHECK(url));
    Sink sink{ {}, nullptr, max, 0, nullptr };
    long code;
    {
        Waiting waiting(ctx);
        code = fetch(address, sink);
    }
    ((jint *) ((jarray) NULL_CHECK(status))->data)[0] = (jint) code;
    if (!code) return nullptr;
    auto out = createArray(ctx, &class_byte, (int) sink.text.size());
    memcpy(out->data, sink.text.data(), sink.text.size());
    return (jobject) out;
}

jbool SM_io_github_lucasstml_towerrogue_update_Net_download_java_lang_String_java_lang_String_long_Array1_long_R_boolean(jcontext ctx, jobject url, jobject path, jlong max, jobject done) {
    std::string address = stringToNative(ctx, (jstring) NULL_CHECK(url)), name = stringToNative(ctx, (jstring) NULL_CHECK(path));
    // The array cannot move, and the caller holds it while this runs
    auto counter = (int64_t *) ((jarray) NULL_CHECK(done))->data;
    Waiting waiting(ctx);
    FILE *f = fopen(name.c_str(), "wb");
    if (!f) return false;
    Sink sink{ {}, f, max, 0, counter };
    long code = fetch(address, sink);
    fflush(f);
    fsync(fileno(f));
    return !fclose(f) && code == 200 && sink.got == max;
}

jobject SM_io_github_lucasstml_towerrogue_update_Net_sha256_java_lang_String_R_java_lang_String(jcontext ctx, jobject path) {
    std::string name = stringToNative(ctx, (jstring) NULL_CHECK(path)), hex;
    {
        Waiting waiting(ctx);
        FILE *f = fopen(name.c_str(), "rb");
        if (f) {
            std::string buffer(1 << 18, 0);
            unsigned char hash[32];
            size_t n;
#ifdef __SWITCH__
            Sha256Context sha;
            sha256ContextCreate(&sha);
            while ((n = fread(buffer.data(), 1, buffer.size(), f)) > 0) sha256ContextUpdate(&sha, buffer.data(), n);
            sha256ContextGetHash(&sha, hash);
#else
            auto sha = EVP_MD_CTX_new();
            EVP_DigestInit_ex(sha, EVP_sha256(), nullptr);
            while ((n = fread(buffer.data(), 1, buffer.size(), f)) > 0) EVP_DigestUpdate(sha, buffer.data(), n);
            EVP_DigestFinal_ex(sha, hash, nullptr);
            EVP_MD_CTX_free(sha);
#endif
            if (!ferror(f)) for (auto b : hash) {
                char s[3];
                snprintf(s, sizeof(s), "%02x", b);
                hex += s;
            }
            fclose(f);
        }
    }
    return hex.empty() ? nullptr : (jobject) stringFromNative(ctx, hex.c_str());
}

jbool SM_io_github_lucasstml_towerrogue_update_Net_isProgram_java_lang_String_long_R_boolean(jcontext ctx, jobject path, jlong size) {
    auto name = stringToNative(ctx, (jstring) NULL_CHECK(path));
    struct stat s{};
    if (stat(name, &s) || s.st_size != size) return false;
    FILE *f = fopen(name, "rb");
    if (!f) return false;
    char head[32] = "";
    size_t n = fread(head, 1, sizeof(head), f);
    fclose(f);
    // The program states its own length; pictures and files follow after it
    uint32_t own;
    memcpy(&own, head + 0x18, 4);
    return n == sizeof(head) && !memcmp(head + 0x10, "NRO0", 4) && own > 0 && own <= size;
}

}
