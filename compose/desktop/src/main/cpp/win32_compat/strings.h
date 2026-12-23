#ifndef TOMENET_WIN32_COMPAT_STRINGS_H
#define TOMENET_WIN32_COMPAT_STRINGS_H

#include <string.h>

#ifndef strcasecmp
#define strcasecmp _stricmp
#endif
#ifndef strncasecmp
#define strncasecmp _strnicmp
#endif
#ifndef bzero
#define bzero(ptr, n) memset((ptr), 0, (n))
#endif
#ifndef bcopy
#define bcopy(src, dst, n) memmove((dst), (src), (n))
#endif

#endif /* TOMENET_WIN32_COMPAT_STRINGS_H */
