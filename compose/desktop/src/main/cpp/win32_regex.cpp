#include "regex.h"

#include <cstring>
#include <regex>
#include <string>

struct RegexHolder {
    std::regex re;
    int cflags;
};

extern "C" {

int regcomp(regex_t *preg, const char *pattern, int cflags) {
    if (!preg || !pattern) return REG_BADPAT;
    preg->impl = nullptr;
    preg->re_nsub = 0;
    preg->cflags = cflags;
    try {
        std::regex_constants::syntax_option_type flags =
            (cflags & REG_EXTENDED) ? std::regex_constants::extended : std::regex_constants::basic;
        if (cflags & REG_ICASE) {
            flags |= std::regex_constants::icase;
        }
        auto *holder = new RegexHolder{std::regex(pattern, flags), cflags};
        preg->impl = holder;
        preg->re_nsub = holder->re.mark_count();
        return 0;
    } catch (const std::regex_error &) {
        return REG_BADPAT;
    } catch (...) {
        return REG_ESPACE;
    }
}

int regexec(const regex_t *preg, const char *string, size_t nmatch, regmatch_t pmatch[], int eflags) {
    if (!preg || !preg->impl || !string) return REG_NOMATCH;
    auto *holder = static_cast<RegexHolder *>(preg->impl);
    try {
        std::regex_constants::match_flag_type mflags = std::regex_constants::match_default;
        if (eflags & REG_NOTBOL) mflags |= std::regex_constants::match_not_bol;
        if (eflags & REG_NOTEOL) mflags |= std::regex_constants::match_not_eol;

        std::cmatch match;
        if (!std::regex_search(string, match, holder->re, mflags)) {
            return REG_NOMATCH;
        }

        if (!(preg->cflags & REG_NOSUB) && pmatch && nmatch > 0) {
            for (size_t i = 0; i < nmatch; i++) {
                if (i < match.size() && match[i].matched) {
                    pmatch[i].rm_so = static_cast<regoff_t>(match.position(i));
                    pmatch[i].rm_eo = static_cast<regoff_t>(match.position(i) + match.length(i));
                } else {
                    pmatch[i].rm_so = -1;
                    pmatch[i].rm_eo = -1;
                }
            }
        }
        return 0;
    } catch (...) {
        return REG_NOMATCH;
    }
}

void regfree(regex_t *preg) {
    if (!preg || !preg->impl) return;
    delete static_cast<RegexHolder *>(preg->impl);
    preg->impl = nullptr;
    preg->re_nsub = 0;
}

size_t regerror(int errcode, const regex_t *preg, char *errbuf, size_t errbuf_size) {
    (void)preg;
    const char *msg = (errcode == REG_NOMATCH) ? "No match" : "Regular expression error";
    size_t len = std::strlen(msg) + 1;
    if (errbuf && errbuf_size > 0) {
        std::strncpy(errbuf, msg, errbuf_size - 1);
        errbuf[errbuf_size - 1] = '\0';
    }
    return len;
}

}
