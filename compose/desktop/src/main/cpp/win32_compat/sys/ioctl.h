#ifndef TOMENET_WIN32_COMPAT_SYS_IOCTL_H
#define TOMENET_WIN32_COMPAT_SYS_IOCTL_H

#ifndef SIOCGIFHWADDR
#define SIOCGIFHWADDR 0x8927
#endif

#ifdef __cplusplus
extern "C" {
#endif
int ioctl(int fd, unsigned long request, ...);
#ifdef __cplusplus
}
#endif

#endif /* TOMENET_WIN32_COMPAT_SYS_IOCTL_H */
