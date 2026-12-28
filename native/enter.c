// Runs one command inside the small Linux system: `enter COMMAND ARGUMENTS...`. Under any other name it runs the command of
// that name, so a link called `git` is git.
//   PALMWRIGHT_ROOT   the folder of the Linux system      PALMWRIGHT_HOME   what is /root in it      PALMWRIGHT_LIB   where proot lies
#include <errno.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static const char *need(const char *name) {
    const char *v = getenv(name);
    if (!v || !*v)
        fprintf(stderr, "enter: %s is not set\n", name), exit(127);
    return v;
}
static char *join(const char *a, const char *b) {
    char *s = malloc(strlen(a) + strlen(b) + 1);
    return strcat(strcpy(s, a), b);
}

int main(int argc, char **argv) {
    const char *root = need("PALMWRIGHT_ROOT"), *home = need("PALMWRIGHT_HOME"), *lib = need("PALMWRIGHT_LIB");
    const char *name = strrchr(argv[0], '/') ? strrchr(argv[0], '/') + 1 : argv[0];
    const int direct = strcmp(name, "enter") && strcmp(name, "libenter.so");
    char cwd[PATH_MAX];
    if (!getcwd(cwd, sizeof cwd))
        strcpy(cwd, "/");
    // The home folder has a short name inside.
    char real[PATH_MAX];
    if (!realpath(home, real))
        strcpy(real, home);
    const size_t n = strlen(real);
    char *where = !strncmp(cwd, real, n) && (!cwd[n] || cwd[n] == '/') ? join("/root", cwd + n) : cwd;
    char **a = calloc(argc + 40, sizeof *a);
    int k = 0;
    a[k++] = join(lib, "/libproot.so");
    a[k++] = "-0", a[k++] = "--link2symlink", a[k++] = "--kill-on-exit", a[k++] = "--sysvipc";
    a[k++] = "-r", a[k++] = (char *)root;
    static const char *const same[] = {"/dev", "/proc", "/sys", "/system", "/apex", "/vendor", "/storage", "/sdcard"};
    for (unsigned i = 0; i < sizeof same / sizeof *same; ++i)
        if (!access(same[i], F_OK))
            a[k++] = "-b", a[k++] = (char *)same[i];
    a[k++] = "-b", a[k++] = join(home, ":/root");
    a[k++] = "-b", a[k++] = (char *)lib;
    a[k++] = "-w", a[k++] = where;
    if (direct)
        a[k++] = (char *)name;
    for (int i = 1; i < argc; ++i)
        a[k++] = argv[i];
    if (!direct && argc < 2)
        a[k++] = "/bin/bash", a[k++] = "-l";
    setenv("PROOT_LOADER", join(lib, "/libloader.so"), 1);
    setenv("PROOT_TMP_DIR", join(root, "/tmp"), 1);
    setenv("HOME", "/root", 1), setenv("USER", "root", 1), setenv("TMPDIR", "/tmp", 1), setenv("LANG", "C.UTF-8", 1);
    setenv("PATH", "/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", 1);
    setenv("SHELL", "/bin/bash", 1);
    unsetenv("LD_LIBRARY_PATH"), unsetenv("LD_PRELOAD"), unsetenv("PALMWRIGHT_ROOT"), unsetenv("PALMWRIGHT_HOME"), unsetenv("PALMWRIGHT_LIB");
    execv(a[0], a);
    fprintf(stderr, "enter: %s: %s\n", a[0], strerror(errno));
    return 127;
}
