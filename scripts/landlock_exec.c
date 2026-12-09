#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/landlock.h>
#include <linux/prctl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

#ifndef landlock_create_ruleset
static inline int landlock_create_ruleset(const struct landlock_ruleset_attr *const attr, const size_t size, const __u32 flags) {
    return syscall(__NR_landlock_create_ruleset, attr, size, flags);
}
#endif
#ifndef landlock_add_rule
static inline int landlock_add_rule(const int ruleset_fd, const enum landlock_rule_type rule_type, const void *const rule_attr, const __u32 flags) {
    return syscall(__NR_landlock_add_rule, ruleset_fd, rule_type, rule_attr, flags);
}
#endif
#ifndef landlock_restrict_self
static inline int landlock_restrict_self(const int ruleset_fd, const __u32 flags) {
    return syscall(__NR_landlock_restrict_self, ruleset_fd, flags);
}
#endif

static void die(const char *msg) {
    fprintf(stderr, "landlock_exec: %s: errno=%d (%s)\n", msg, errno, strerror(errno));
    _exit(127);
}

static __u64 file_access_only(__u64 access) {
    __u64 dir_only = LANDLOCK_ACCESS_FS_READ_DIR | LANDLOCK_ACCESS_FS_REMOVE_DIR | LANDLOCK_ACCESS_FS_MAKE_DIR | LANDLOCK_ACCESS_FS_MAKE_REG | LANDLOCK_ACCESS_FS_MAKE_SOCK | LANDLOCK_ACCESS_FS_MAKE_FIFO | LANDLOCK_ACCESS_FS_MAKE_BLOCK | LANDLOCK_ACCESS_FS_MAKE_SYM;
#ifdef LANDLOCK_ACCESS_FS_REFER
    dir_only |= LANDLOCK_ACCESS_FS_REFER;
#endif
    return access & ~dir_only;
}

static void add_path_rule(int ruleset_fd, const char *path, __u64 allowed) {
    int fd = open(path, O_PATH | O_CLOEXEC);
    if (fd < 0) {
        fprintf(stderr, "landlock_exec: skip path %s: %s\n", path, strerror(errno));
        return;
    }
    struct stat st;
    if (fstat(fd, &st) == 0 && !S_ISDIR(st.st_mode)) {
        allowed = file_access_only(allowed);
    }
    struct landlock_path_beneath_attr attr = {0};
    attr.allowed_access = allowed;
    attr.parent_fd = fd;
    if (landlock_add_rule(ruleset_fd, LANDLOCK_RULE_PATH_BENEATH, &attr, 0) != 0) {
        int e = errno;
        close(fd);
        errno = e;
        fprintf(stderr, "landlock_exec: path=%s\n", path);
        die("landlock_add_rule failed");
    }
    close(fd);
}

int main(int argc, char **argv) {
    /* Usage: landlock_exec --ro PATH --rw PATH -- CMD... */
    int abi = landlock_create_ruleset(NULL, 0, LANDLOCK_CREATE_RULESET_VERSION);
    if (abi < 0) die("landlock not supported");
    __u64 access_ro = LANDLOCK_ACCESS_FS_READ_FILE | LANDLOCK_ACCESS_FS_READ_DIR | LANDLOCK_ACCESS_FS_EXECUTE;
    __u64 access_rw = access_ro | LANDLOCK_ACCESS_FS_WRITE_FILE | LANDLOCK_ACCESS_FS_REMOVE_DIR | LANDLOCK_ACCESS_FS_REMOVE_FILE | LANDLOCK_ACCESS_FS_MAKE_CHAR | LANDLOCK_ACCESS_FS_MAKE_DIR | LANDLOCK_ACCESS_FS_MAKE_REG | LANDLOCK_ACCESS_FS_MAKE_SOCK | LANDLOCK_ACCESS_FS_MAKE_FIFO | LANDLOCK_ACCESS_FS_MAKE_BLOCK | LANDLOCK_ACCESS_FS_MAKE_SYM;
#ifdef LANDLOCK_ACCESS_FS_REFER
    if (abi >= 2) access_rw |= LANDLOCK_ACCESS_FS_REFER;
#endif
#ifdef LANDLOCK_ACCESS_FS_TRUNCATE
    if (abi >= 3) { access_ro |= LANDLOCK_ACCESS_FS_TRUNCATE; access_rw |= LANDLOCK_ACCESS_FS_TRUNCATE; }
#endif
    /* ABI5 adds IOCTL_DEV; ABI9 adds RESOLVE_UNIX etc. Only include rights known to headers+ABI. */
#ifdef LANDLOCK_ACCESS_FS_IOCTL_DEV
    if (abi >= 5) { access_ro |= LANDLOCK_ACCESS_FS_IOCTL_DEV; access_rw |= LANDLOCK_ACCESS_FS_IOCTL_DEV; }
#endif
    struct landlock_ruleset_attr ruleset_attr = {0};
    ruleset_attr.handled_access_fs = access_rw;
    int ruleset_fd = landlock_create_ruleset(&ruleset_attr, sizeof(ruleset_attr), 0);
    if (ruleset_fd < 0) die("create_ruleset failed");

    int i = 1;
    int cmd_idx = -1;
    for (; i < argc; i++) {
        if (strcmp(argv[i], "--") == 0) { cmd_idx = i + 1; break; }
        if (strcmp(argv[i], "--ro") == 0 && i + 1 < argc) { add_path_rule(ruleset_fd, argv[++i], access_ro); continue; }
        if (strcmp(argv[i], "--rw") == 0 && i + 1 < argc) { add_path_rule(ruleset_fd, argv[++i], access_rw); continue; }
        fprintf(stderr, "landlock_exec: bad arg: %s\n", argv[i]); return 2;
    }
    if (cmd_idx < 0 || cmd_idx >= argc) { fprintf(stderr, "landlock_exec: missing -- CMD\n"); return 2; }
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0) die("prctl no_new_privs failed");
    if (landlock_restrict_self(ruleset_fd, 0) != 0) die("restrict_self failed");
    close(ruleset_fd);
    /* Close inherited descriptors except stdin/stdout/stderr. */
    long maxfd = sysconf(_SC_OPEN_MAX);
    if (maxfd < 0) maxfd = 1024;
    for (int fd = 3; fd < maxfd; fd++) close(fd);
    execvp(argv[cmd_idx], &argv[cmd_idx]);
    die("execvp failed");
}
