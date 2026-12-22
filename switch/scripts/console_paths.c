// LD_PRELOAD for the test program: file names behave as on the console, where an empty part ("a//b") is an error.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
static int bad(const char *p, const char *what) {
    const char *own = strstr(p, "romfs:") ? strstr(p, "romfs:") : strstr(p, "sdmc:");
    if (!own) return 0;
    int no = strstr(own, "//") != 0;
    fprintf(stderr, "PATH %s %s%s\n", what, own, no ? "  REFUSED" : "");
    if (no) errno = 138;
    return no;
}
FILE *fopen(const char *p, const char *m) { FILE *(*f)(const char *, const char *) = dlsym(RTLD_NEXT, "fopen"); return bad(p, "open") ? 0 : f(p, m); }
FILE *fopen64(const char *p, const char *m) { FILE *(*f)(const char *, const char *) = dlsym(RTLD_NEXT, "fopen64"); return bad(p, "open") ? 0 : f(p, m); }
int stat(const char *p, struct stat *s) { int (*f)(const char *, struct stat *) = dlsym(RTLD_NEXT, "stat"); return bad(p, "stat") ? -1 : f(p, s); }
int mkdir(const char *p, mode_t m) { int (*f)(const char *, mode_t) = dlsym(RTLD_NEXT, "mkdir"); return bad(p, "mkdir") ? -1 : f(p, m); }
int rename(const char *a, const char *b) { int (*f)(const char *, const char *) = dlsym(RTLD_NEXT, "rename"); return bad(a, "rename") || bad(b, "rename") ? -1 : f(a, b); }
