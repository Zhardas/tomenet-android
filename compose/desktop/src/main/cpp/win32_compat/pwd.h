#ifndef TOMENET_WIN32_COMPAT_PWD_H
#define TOMENET_WIN32_COMPAT_PWD_H

struct passwd {
    char *pw_name;
    char *pw_passwd;
    int pw_uid;
    int pw_gid;
    char *pw_gecos;
    char *pw_dir;
    char *pw_shell;
};

#ifdef __cplusplus
extern "C" {
#endif
struct passwd *getpwuid(int uid);
struct passwd *getpwnam(const char *name);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_PWD_H */
