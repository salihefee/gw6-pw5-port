// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// R930: tells the touch chip about the screen, as stock's SemInputDeviceManagerService does through
// Samsung's sysinput service (HANDOFF A9, row 2).
//   screen on:  2,1 -> driver opens the chip: wake-up command, set up again. A hung chip recovers
//   here, as on stock. off / doze: <state>,0 and <state>,1 -> driver closes it: low-power tap
//   detection with aot_enable 1, stopped with 0 aot_enable and 21: Pixel's own touch decision,
//   persist.sys.touch_standby (WearTouchMediator; 1 or unset = touch on, 0 = off). Pixel's
//   init.target.rc locks its chip with it, screen on or not. Here: dark -> aot_enable 0 (chip
//   stopped); screen on (Water lock) -> also 21, stock's own "force off". Android switches its
//   touch input off and on together with the property, so the chip is never closed while Android
//   wants touch.
// Touch bezel: bezel_enable, stock's
// setting_touch_bezel_on, which R930State passes on as debug.r930.bezel. The driver keeps it and
// gives it to the chip again at each setup; without the command it is off.
// A tap in low-power mode reaches Android as a normal short touch (ztm730_send_wakeup_event), which
// Pixel's Touch-to-wake takes (tested 2026-12-29). Sources, all events, no polling:
// debug.tracing.screen_state (Android sets it at every change), persist.sys.touch_standby and
// debug.r930.bezel. They may come in any order. Own small program without binder, so that nothing
// can hold it up. When it ends, it leaves the chip open: without it touch works as before.
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#ifndef TSP
#define TSP "/sys/class/sec/tsp/"
#include <android/log.h>
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "r930touch", __VA_ARGS__)
#endif
#include <sys/system_properties.h>
#define STANDBY "persist.sys.touch_standby"
#define BEZEL "debug.r930.bezel"
static pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
static int scr = -1, lock;  // wanted: Android's display state, touch switched off by Pixel
static int bezel = -1;      // wanted: 1 on, 0 off, -1 = nobody has said it yet
static int shown = -1, aot = -1, turns = -1,
           bad;  // what the chip was told last; -1 = not known, told again at the next event
static int put(const char* f, const char* v) {
    char p[100];
    snprintf(p, 100, TSP "%s", f);
    int h = open(p, O_WRONLY | O_CLOEXEC), n = strlen(v),
        r = h < 0                 ? -1
            : write(h, v, n) == n ? 0
                                  : -1,
        e = errno;
    if (h >= 0) close(h);
    if (r && bad++ % 100 == 0) LOG("%s <- %s failed: %s", f, v, strerror(e));
    return r;
}
static void touch_to_wake(int a) {
    char c[20];
    snprintf(c, 20, "aot_enable,%d", a);
    if (a != aot) aot = put("cmd", c) ? -1 : a;
}
static void touch_bezel(void) {
    char c[20];
    if (bezel < 0 || bezel == turns) return;
    snprintf(c, 20, "bezel_enable,%d", bezel);
    turns = put("cmd", c) ? -1 : bezel;
}
/** scr: 2 = on, 1 = off, 3 and 4 = always-on display, 5 and 6 = on, others (go to the driver as
 * they are, like on stock). Called with the lock held. */
static void apply(void) {
    int lit = scr == 2 || scr > 4, s = lit && lock ? 21 : lit && shown == 21 ? 2 : scr, r = 0;
    char v[16];
    if (lock) touch_to_wake(0);  // before closing: straight to "stopped"
    if (s > 0 && s != shown &&
        !(s == 21 &&
          (shown == 1 || shown == 3 ||
           shown == 4))) {  // woken while touch is off: the chip is closed already and stays so
        if (s != 2 && s != 21) {
            snprintf(v, 16, "%d,0", s);
            r = put("enabled", v);
        }
        snprintf(v, 16, "%d,1", s);
        r |= put("enabled", v);
        shown = r ? -1 : s;
    }
    if (!lock) touch_to_wake(1);  // after opening: with the screen on the driver only notes it
    touch_bezel();
}
static void rd(void* c, const char* n, const char* v, uint32_t s) {
    strlcpy(c, v, PROP_VALUE_MAX);
}
static void follow(const char* name, void (*f)(const char*)) {
    const prop_info* p;
    uint32_t n = 0;
    char v[PROP_VALUE_MAX];
    for (uint32_t g = __system_property_area_serial(); !(p = __system_property_find(name));)
        __system_property_wait(0, g, &g, 0);  // until it is first set
    for (;;) {
        uint32_t was;
        __system_property_read_callback(p, rd, v);
        was = __system_property_serial(p);
        __system_property_read_callback(p, rd, v);
        f(v);
        __system_property_wait(p, was, &n, 0);
    }
}
static void screens(const char* v) {
    int s = atoi(v);
    pthread_mutex_lock(&mu);
    if (s > 0 && s < 7) scr = s;
    apply();
    pthread_mutex_unlock(&mu);
}
static void standby(const char* v) {
    int l = !strcmp(v, "0");
    pthread_mutex_lock(&mu);
    if (l != lock) LOG("touch %s by Android", l ? "off" : "on");
    lock = l;
    apply();
    pthread_mutex_unlock(&mu);
}
static void turning(const char* v) {
    pthread_mutex_lock(&mu);
    if (!strcmp(v, "0") || !strcmp(v, "1")) bezel = *v - '0';
    apply();
    pthread_mutex_unlock(&mu);
}
static void* third(void* u) {
    follow(BEZEL, turning);
    return u;
}
static void* second(void* u) {
    follow(STANDBY, standby);
    return u;
}
int main(void) {
    sigset_t s;
    sigemptyset(&s);
    sigaddset(&s, SIGTERM);
    sigaddset(&s, SIGINT);
    pthread_sigmask(SIG_BLOCK, &s, 0);
    extern void* first(void*);
    pthread_t a, b, d;
    int x;
    if (pthread_create(&a, 0, second, 0) || pthread_create(&b, 0, first, 0) ||
        pthread_create(&d, 0, third, 0)) {
        put("enabled", "2,1");
        return 1;
    }
    LOG("started");
    sigwait(&s, &x);
    pthread_mutex_lock(&mu);
    put("enabled", "2,1");
    LOG("ended, chip open");
    _exit(0);  // the lock stays taken: no thread may close it again
}
void* first(void* u) {
    follow("debug.tracing.screen_state", screens);
    return u;
}
