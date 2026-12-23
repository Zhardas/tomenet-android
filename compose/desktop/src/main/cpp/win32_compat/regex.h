#ifndef TOMENET_WIN32_COMPAT_REGEX_H
#define TOMENET_WIN32_COMPAT_REGEX_H

#include <stddef.h>

#define REG_EXTENDED 1
#define REG_ICASE    2
#define REG_NOSUB    4
#define REG_NEWLINE  8

#define REG_NOTBOL   1
#define REG_NOTEOL   2

#define REG_NOMATCH  1
#define REG_BADPAT   2
#define REG_ESPACE   12

typedef ptrdiff_t regoff_t;

typedef struct {
    regoff_t rm_so;
    regoff_t rm_eo;
} regmatch_t;

typedef struct {
    void *impl;
    size_t re_nsub;
    int cflags;
} regex_t;

#ifdef __cplusplus
extern "C" {
#endif
int regcomp(regex_t *preg, const char *pattern, int cflags);
int regexec(const regex_t *preg, const char *string, size_t nmatch, regmatch_t pmatch[], int eflags);
void regfree(regex_t *preg);
size_t regerror(int errcode, const regex_t *preg, char *errbuf, size_t errbuf_size);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_REGEX_H */
