// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Laptop test of r930touch.c: usage touch <scenario>; prints the writes to the chip and, after "=",
// what the chip then does (open, tap, stopped). cc -I. touch.c scenario: s<n> screen state, t<v>
// persist.sys.touch_standby, b<v> debug.r930.bezel, S<n> T<v> B<v> the same but set before the
// program starts, f<n> the next n writes fail, k end of program;
//   R<n> n random runs against the rule "open = screen on and touch not off; dark = tap, or stopped
//   when off", each run started anew by run.sh with its own seed
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
static char TSPDIR[] = "";
#define TSP ""
#define LOG(...) (void)0
#define strlcpy(a, b, n) snprintf(a, n, "%s", b)
#include <fcntl.h>
#include <signal.h>
#include <stdlib.h>
#include <unistd.h>
static pthread_mutex_t om = PTHREAD_MUTEX_INITIALIZER;
static int fail;
static char out[1 << 16];
// the driver, from zinitix_ts.ko: enabled_store, aot_enable, ztm730_input_open, ztm730_input_close
static int d_en = 1, d_aot, d_pw = 2;  // power: 0 stopped, 1 low power, 2 on
static void drv(int cmd, const char* v) {
    int a = 0, b = 0;
    if (cmd && !strncmp(v, "bezel_enable,", 13)) return;  // only kept by the driver
    if (cmd) {
        sscanf(v, "aot_enable,%d", &a);
        d_aot = a;
        if (d_pw == 1 && !a)
            d_pw = 0;
        else if (d_pw == 0 && a)
            d_pw = 1;
        return;
    }
    if (sscanf(v, "%d,%d", &a, &b) != 2) return;
    if ((a == 2 && b == 1) || a == 22) {
        if (!d_en) {
            d_en = 1;
            d_pw = 2;
        }
    } else if (((a == 1 && b == 0) || a == 3 || a == 4 || a == 20 || a == 21) && d_en) {
        d_en = 0;
        d_pw = d_aot ? 1 : 0;
    }
}
static int fake_open(const char* p) {
    return !strcmp(p, "cmd") ? 100 : 101;
}
static ssize_t fake_write(int h, const char* v, size_t n) {
    pthread_mutex_lock(&om);
    int f = fail;
    if (f)
        fail--;
    else {
        drv(h == 100, v);
        if (strlen(out) < 60000) sprintf(out + strlen(out), "%s%s;", h == 100 ? "" : "e", v);
    }
    pthread_mutex_unlock(&om);
    return f ? -1 : (ssize_t)n;
}
#define main touch_main
#define open(p, f) fake_open(p)
#define write(h, v, n) fake_write(h, v, n)
#define close(h) (void)(h)
static _Atomic int ended;
#define _exit(x) \
    for (ended = 1;;) pause()
#include "../r930touch.c"
#undef main
#undef _exit
prop_info P[3] = {{"debug.tracing.screen_state", "", 0, 0},
                  {"persist.sys.touch_standby", "", 0, 0},
                  {"debug.r930.bezel", "", 0, 0}};
pthread_mutex_t pm = PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t pc = PTHREAD_COND_INITIALIZER;
uint32_t area = 1;
static void set(int i, const char* v) {
    pthread_mutex_lock(&pm);
    strcpy(P[i].v, v);
    P[i].s += 2;
    P[i].set = 1;
    area++;
    pthread_cond_broadcast(&pc);
    pthread_mutex_unlock(&pm);
}
static void* go(void* u) {
    touch_main();
    return u;
}
static void settle(void) {
    // after its end the program does nothing more: only a pause can show that
    for (int i = 0; i < 5000 && !(ended || quiet()); i++) usleep(1000);
    if (ended) usleep(20000);
}
static const char* chip(void) {
    return d_pw == 2 ? "open" : d_pw == 1 ? "tap" : "stopped";
}
int main(int c, char** v) {
    int i = 1;
    sigset_t s;
    sigemptyset(&s);
    sigaddset(&s, SIGTERM);
    pthread_sigmask(SIG_BLOCK, &s, 0);
    for (; i < c && (v[i][0] == 'S' || v[i][0] == 'T' || v[i][0] == 'B' || v[i][0] == 'D'); i++)
        if (v[i][0] == 'D') {
            d_en = 0;
            d_pw = 0;
        } else
            set(v[i][0] == 'T' ? 1 : v[i][0] == 'B' ? 2 : 0, v[i] + 1);
    pthread_t t;
    pthread_create(&t, 0, go, 0);
    settle();
    for (; i < c; i++) {
        if (v[i][0] == 's')
            set(0, v[i] + 1);
        else if (v[i][0] == 't')
            set(1, v[i] + 1);
        else if (v[i][0] == 'b')
            set(2, v[i] + 1);
        else if (v[i][0] == 'f') {
            pthread_mutex_lock(&om);
            fail = atoi(v[i] + 1);
            pthread_mutex_unlock(&om);
        } else if (v[i][0] == 'k') {
            kill(getpid(), SIGTERM);
            for (int i = 0; i < 5000 && !ended; i++) usleep(1000);
        } else if (v[i][0] == 'R') {  // random changes, some so quick that both programs' threads
                                      // meet; the end state must always fit
            unsigned q = atoi(v[i] + 1);
            int st[] = {1, 2, 3, 4}, sc = 2, lk = 0;
            set(0, "2");
            set(1, "1");
            settle();
            for (int n = 0; n < 60; n++) {
                for (int k = rand_r(&q) % 4; k >= 0; k--) {
                    char b[4];
                    if (rand_r(&q) % 2) {
                        sc = st[rand_r(&q) % 4];
                        sprintf(b, "%d", sc);
                        set(0, b);
                    } else {
                        lk = rand_r(&q) % 2;
                        set(1, lk ? "0" : "1");
                    }
                    if (rand_r(&q) % 2) usleep(rand_r(&q) % 300);
                }
                settle();
                pthread_mutex_lock(&om);
                const char* w = lk ? "stopped" : sc == 2 ? "open" : "tap";
                int bad_ = strcmp(w, chip());
                pthread_mutex_unlock(&om);
                if (bad_) {
                    printf("run %d: screen %d off %d chip %s\n", n, sc, lk, chip());
                    fflush(stdout);
                    _exit(1);
                }
            }
            puts("fits");
            fflush(stdout);
            _exit(0);
        }
        settle();
    }
    pthread_mutex_lock(&om);
    printf("%s=%s\n", out, chip());
    fflush(stdout);
    _exit(0);
}
