// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <string.h>
#include <sys/mount.h>
#include <sys/reboot.h>
#include <sys/stat.h>
#include <sys/statfs.h>
#include <sys/syscall.h>
#include <unistd.h>
static void mod(const char* p) {
    int f = open(p, O_RDONLY);
    if (f < 0) return;
    long r = syscall(SYS_finit_module, f, "", 0);
    printf("mod %s %s\n", p, r ? strerror(errno) : "ok");
    close(f);
}
int main() {
    setvbuf(stdout, 0, _IONBF, 0);
    mkdir("/dev", 0755);
    mkdir("/d", 0755);
    mkdir("/proc", 0755);
    mount("d", "/dev", "devtmpfs", 0, 0);
    mount("p", "/proc", "proc", 0, 0);
    int c = open("/dev/console", O_RDWR);
    if (c >= 0) {
        dup2(c, 1);
        dup2(c, 2);
    }
    char n[32];
    for (int i = 0; i < 20; i++) {
        sprintf(n, "/m%02d.ko", i);
        mod(n);
    }
    sleep(1);
    const char* o =
            "usrquota,grpquota,fsync_mode=nobarrier,reserve_root=32768,resgid=5678,inlinecrypt,"
            "discard";
    for (int k = 0; k < 2; k++) {
        int r = mount("/dev/vda", "/d", "f2fs", MS_NOATIME | MS_NOSUID | MS_NODEV, o);
        printf("RESULT mount %d: %s\n", k, r ? strerror(errno) : "ok");
        if (r) break;
        struct statfs s;
        statfs("/d", &s);
        printf("RESULT size %lld MB free %lld MB avail %lld MB\n",
               (long long)s.f_blocks * s.f_bsize >> 20, (long long)s.f_bfree * s.f_bsize >> 20,
               (long long)s.f_bavail * s.f_bsize >> 20);
        if (!k) {
            static char b[1 << 20];
            memset(b, 0x5a, sizeof b);
            int f = open("/d/big", O_CREAT | O_WRONLY, 0600);
            long w = 0;
            for (int i = 0; i < 1500; i++)
                if (write(f, b, sizeof b) == (long)sizeof b) w++;
            int e = fsync(f);
            close(f);
            printf("RESULT wrote %ld MB fsync %d\n", w, e);
        } else {
            struct stat t;
            int r2 = stat("/d/big", &t);
            printf("RESULT after remount big=%lld (%d)\n", (long long)t.st_size >> 20, r2);
            unlink("/d/big");
            DIR* d = opendir("/d");
            struct dirent* e;
            while ((e = readdir(d))) printf("RESULT entry %s\n", e->d_name);
            closedir(d);
        }
        printf("RESULT umount %d\n", umount("/d"));
    }
    sync();
    reboot(RB_POWER_OFF);
}
