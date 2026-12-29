// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// R930: records every sleep by itself and hands it to the shim (root, live test; HANDOFF 34.20).
// Follows night.c, which recorded the first night.
//   r930night <work dir> <hand-over dir>
// Always on: the chip's sleep detector (30) and sleep analyzer (31; sends only while asleep).
// Asleep -> blood oxygen light (36) and skin temperature (50, one value a minute) on, each only
// while Fitbit wants it (<hand-over>/want, written by the shim), and everything is recorded into
// <work>/cur.part; awake -> light off. The night ends after 30 min awake, 2 min on the charger or
// 10 min off the wrist, and is moved to <hand-over>/<start>.night, where the shim (system_server)
// turns it into Fitbit's records and renames it to .sent. Survives its own restart. Also passes the
// body profile, which the shim leaves in <hand-over>/profile, to the chip, because Samsung's driver
// drops it: without it no calories. The only one that tells the chip about the device: Bedtime,
// Battery Saver, wrist and button side when they change (from R930State.java); time and zone at the
// start, when they really change, every 12 h and at every screen-off; screen on/off whenever it
// changes, like stock's WDisplay.java. With "off" the chip collects heart rate and blood oxygen
// instead of waking the watch every second. File: records of kind(1: D data, M message, E event
// text) type(1) len(2) wall ms(8) payload, little endian. Laptop test: cc -DSIM, see test/sim.c.
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/timerfd.h>
#include <sys/xattr.h>
#include <time.h>
#include <unistd.h>
#define CID 931
#define MAXF (4 << 20)
#define MIN_ 60000LL
#define AWAKE_END (30 * MIN_)  // awake this long: the night is over
#define OFF_AGAIN \
    30000LL  // off the wrist this long: awake when worn again, as in Pixel's chip program
#define CHARGE_END (2 * MIN_)
#define OFF_END (10 * MIN_)
#define SILENT (35 * MIN_)  // asleep, but the analyzer (every 5 min) is silent: waking was missed
#define LONGEST (16 * 60 * MIN_)
#define RESUME (20 * MIN_)      // an unfinished file younger than this is continued after a restart
#define KEEP 7                  // nights that stay on the watch
#define FREE_START (200 << 10)  // KB free on /data to start a night
#define FREE_STOP (100 << 10)   // and to go on recording
#ifndef TFD_TIMER_CANCEL_ON_SET
#define TFD_TIMER_CANCEL_ON_SET 2
#endif
typedef long long ll;
static pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
static FILE* out;
static int evfd = -1;
static long fsize;
static volatile sig_atomic_t quit, changed;  // changed: wrist, charger or a setting
static volatile int lit = -1;  // screen: 1 on, 0 off or always-on display, -1 not known
// from the listener thread, under mu
static int asleep, edge, reset, missed, n31, n36;
static ll last31;
static uint8_t wait_[16384];
static int waits;  // packets that came before the file was open
static void data(int code, int t, const uint8_t* d, int n);
// What the chip itself says, whether or not the night is recorded: 1 asleep. For automatic Bedtime
// (R930Hub.java)
static int said, gave;
static ll offAt, saidAt;

#ifdef SIM
#include "test/sim.c"
#else
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/binder_status.h>
#include <dlfcn.h>
#include <sys/system_properties.h>
#define D "vendor.samsung.semsensorservices.ISemSensorServices"
static ll now(int c) {
    struct timespec t;
    clock_gettime(c, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}
static void nap(int s) {
    sleep(s);
}
static void napms(int ms) {
    usleep(ms * 1000);
}
static void arm(int fd, ll ms) {
    struct itimerspec i = {{ms / 1000, 0}, {ms / 1000, 0}};
    timerfd_settime(fd, 0, &i, 0);
}
static AIBinder *s, *lis;
static AIBinder* (*chk)(const char*);
static void* cr(void* a) {
    return a;
}
static void de(void* a) {
    (void)a;
}
static binder_status_t none(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    return STATUS_UNKNOWN_TRANSACTION;
}
struct buf {
    int n;
    uint8_t d[8192];
};
static bool bytes(void* a, int32_t n, int8_t** p) {
    struct buf* b = a;
    if (n > (int)sizeof b->d) return false;
    b->n = n < 0 ? 0 : n;
    *p = n > 0 ? (int8_t*)b->d : 0;
    return true;
}
static binder_status_t cb(AIBinder* x, transaction_code_t c, const AParcel* i, AParcel* o) {
    AStatus* ok = AStatus_newOk();
    AParcel_writeStatusHeader(o, ok);
    AStatus_delete(ok);
    if (c == 0xffffff) return AParcel_writeInt32(o, 1);
    if (c == 0xfffffe)
        return AParcel_writeString(o, "1025973bd1eb1193030bedffcd031609393a38f9", 40);
    if (c != 1 && c != 2) return STATUS_OK;
    static __thread struct buf b;
    int32_t t = 0;
    b.n = 0;
    if (AParcel_readInt32(i, &t) || AParcel_readByteArray(i, &b, bytes)) return STATUS_OK;
    data(c, t, b.d, b.n);
    return STATUS_OK;
}
// code 1 enable(client,type,null) 2 disable(client,type) 3 updateSensorConfig(client,type,cfg) 4
// setDataMessage(id,bytes) 5 setDataListener
static int call(int code, int a, int b, const uint8_t* p, int n) {
    if (!s) return -1;
    AParcel *i, *o = 0;
    int r = AIBinder_prepareTransaction(s, &i);
    if (r) return r;
    if (code == 5)
        AParcel_writeStrongBinder(i, lis);
    else if (code == 4) {
        AParcel_writeInt32(i, a);
        AParcel_writeByteArray(i, (const int8_t*)p, n);
    } else {
        AParcel_writeInt32(i, a);
        AParcel_writeInt32(i, b);
        if (code == 1) AParcel_writeInt32(i, 0);
        if (code == 3) {
            AParcel_writeInt32(i, 1);
            int32_t st = AParcel_getDataPosition(i);
            AParcel_writeInt32(i, 0);
            AParcel_writeInt32(i, b);
            AParcel_writeInt32(i, 0);
            AParcel_writeByteArray(i, (const int8_t*)p, n);
            int32_t e = AParcel_getDataPosition(i);
            AParcel_setDataPosition(i, st);
            AParcel_writeInt32(i, e - st);
            AParcel_setDataPosition(i, e);
        }
    }
    r = AIBinder_transact(s, code, &i, &o, 0);
    if (r) return r;
    AStatus* t = 0;
    AParcel_readStatusHeader(o, &t);
    r = AStatus_isOk(t) ? 0 : -1000 - AStatus_getExceptionCode(t);
    AStatus_delete(t);
    AParcel_delete(o);
    return r;
}
static int link_(void) {  // finds the sensor service and becomes its listener (it has one place)
    static AIBinder_Class* k;
    if (!k) k = AIBinder_Class_define(D, cr, de, none);
    AIBinder* q = chk(D "/default");
    if (!q) return -1;
    if (!AIBinder_associateClass(q, k)) {
        AIBinder_decStrong(q);
        return -2;
    }
    if (s) AIBinder_decStrong(s);
    s = q;
    return call(5, 0, 0, 0, 0);
}
static int alive(void) {
    return s && !AIBinder_ping(s);
}
static int init_(void) {
    void* h = dlopen("libbinder_ndk.so", RTLD_NOW);
    if (!h) return 1;
    chk = dlsym(h, "AServiceManager_checkService");
    void (*pool)(void) = dlsym(h, "ABinderProcess_startThreadPool");
    void (*vin)(AIBinder*) = dlsym(h, "AIBinder_markVintfStability");
    if (!chk || !pool || !vin) return 1;
    lis = AIBinder_new(AIBinder_Class_define(D "Callback", cr, de, cb), 0);
    vin(lis);
    pool();
    return 0;
}
static int geti(const char* f) {
    char b[32] = "";
    FILE* h = fopen(f, "r");
    if (!h) return -1;
    if (!fgets(b, 32, h)) b[0] = 0;
    fclose(h);
    return atoi(b);
}
static int bat(void) {
    return geti("/sys/class/power_supply/battery/capacity");
}
static int charging(void) {
    char b[32] = "";
    FILE* h = fopen("/sys/class/power_supply/battery/status", "r");
    if (!h) return 0;
    (void)!fgets(b, 32, h);
    fclose(h);
    return strncmp(b, "Discharging", 11) != 0;
}
/** From hrkeep, which holds Samsung's wrist detector. Never set counts as worn, so that a missing
 * helper does not end a night. */
static int worn(void) {
    char b[PROP_VALUE_MAX] = "";
    return __system_property_get("debug.r930.worn", b) < 1 || strcmp(b, "0");
}
/** Bedtime, saver, button side, wrist from R930State.java; 0 if it has said nothing yet. */
static int device_(int* v) {
    char b[PROP_VALUE_MAX] = "";
    return __system_property_get("debug.r930.state", b) > 0 &&
           sscanf(b, "%d %d %d %d", v, v + 1, v + 2, v + 3) == 4;
}
static int once(void) {
    char b[PROP_VALUE_MAX] = "";
    if (__system_property_get("debug.r930.booted", b) > 0) return 0;
    __system_property_set("debug.r930.booted", "1");
    return 1;
}  // true once per start of the watch
static int off_(void) {
    char b[PROP_VALUE_MAX] = "";
    return (__system_property_get("debug.r930.night", b) > 0 && !strcmp(b, "0")) ||
           (__system_property_get("debug.r930.spo2", b) > 0 && !strcmp(b, "0"));
}  // the shim's off switches
/** Android writes its display state here at every change: 1 off, 2 on, 3 doze, 4 doze suspended, 6
 * on suspended. Same rule as stock's WDisplay.java. */
static void poke(void);
static void rd_(void* c, const char* n, const char* v, uint32_t s) {
    *(int*)c = atoi(v);
}
static void* screens(void* u) {
    const prop_info* p;
    while (!(p = __system_property_find("debug.tracing.screen_state"))) sleep(10);
    for (uint32_t n = 0;;) {
        uint32_t was = __system_property_serial(p);
        int v = 0;
        __system_property_read_callback(p, rd_, &v);
        int l = v == 2 ? 1 : v == 1 || v == 3 || v == 4 || v == 6 ? 0 : lit;
        if (l != lit) {
            lit = l;
            poke();
        }
        __system_property_wait(p, was, &n, 0);
    }
    return u;
}
/** A descriptor that becomes readable when the clock is set, or when the watch wakes from sleep. */
static int clockfd(void) {
    int f = timerfd_create(CLOCK_REALTIME, TFD_NONBLOCK);
    struct itimerspec i = {{0, 0}, {2147000000, 0}};
    timerfd_settime(f, TFD_TIMER_ABSTIME | TFD_TIMER_CANCEL_ON_SET, &i, 0);
    return f;
}
static int clockevent(int f) {
    uint64_t x;
    if (read(f, &x, 8) >= 0 || errno != ECANCELED) return 0;
    struct itimerspec i = {{0, 0}, {2147000000, 0}};
    timerfd_settime(f, TFD_TIMER_ABSTIME | TFD_TIMER_CANCEL_ON_SET, &i, 0);
    return 1;
}
/** Wrist (hrkeep) and Bedtime, saver, position, charger (R930State.java): the main loop looks at
 * once. */
static void* events(void* name) {
    const prop_info* p;
    uint32_t n = 0;
    for (uint32_t g = __system_property_area_serial(); !(p = __system_property_find(name));)
        __system_property_wait(0, g, &g, 0);
    for (uint32_t was;; __system_property_wait(p, was, &n, 0)) {
        was = __system_property_serial(p);
        changed = 1;
        poke();
    }
    return 0;
}
static void watch_(void) {
    pthread_t t;
    if (!pthread_create(&t, 0, screens, 0)) pthread_detach(t);
    if (!pthread_create(&t, 0, events, "debug.r930.worn")) pthread_detach(t);
    if (!pthread_create(&t, 0, events, "debug.r930.state")) pthread_detach(t);
}
static void lock(int on) {
    int h = open(on ? "/sys/power/wake_lock" : "/sys/power/wake_unlock", O_WRONLY);
    if (h >= 0) {
        (void)!write(h, "r930night", 9);
        close(h);
    }
}
static int give(const char* p) {
    return chown(p, 1000, 1000) || chmod(p, 0600) ||
           setxattr(p, "security.selinux", "u:object_r:system_data_file:s0", 31, 0);
}  // for system_server
static ll freekb(const char* d) {
    struct statvfs f = {0};
    return statvfs(d, &f) ? 1 << 20 : (ll)f.f_bavail * f.f_frsize >> 10;
}
#endif

static void poke(void) {
    uint64_t o = 1;
    (void)!write(evfd, &o, 8);
}
static void onsig(int x) {
    (void)x;
    quit = 1;
    poke();
}
static void put(char k, int t, ll w, const void* p, int n) {  // under mu
    uint8_t h[12];
    uint16_t l = n;
    h[0] = k;
    h[1] = t;
    memcpy(h + 2, &l, 2);
    memcpy(h + 4, &w, 8);
    if (out && fsize < MAXF) {
        fwrite(h, 1, 12, out);
        fwrite(p, 1, n, out);
        fsize += 12 + n;
    }
}
static void ev(const char* f, ...) {
    char b[200];
    va_list a;
    va_start(a, f);
    int n = vsnprintf(b, sizeof b, f, a);
    va_end(a);
    if (n > 199) n = 199;
    ll w = now(CLOCK_REALTIME);
    pthread_mutex_lock(&mu);
    put('E', 0, w, b, n);
    pthread_mutex_unlock(&mu);
    time_t t = w / 1000;
    struct tm m;
    localtime_r(&t, &m);
    printf("%02d.%02d. %02d:%02d:%02d %s\n", m.tm_mday, m.tm_mon + 1, m.tm_hour, m.tm_min, m.tm_sec,
           b);
}
/** Every packet (1) and message (2) of the chip, on the service's thread. */
static void data(int code, int t, const uint8_t* d, int n) {
    int p = 0;
    ll w = now(CLOCK_REALTIME);
    pthread_mutex_lock(&mu);
    if (code == 1 && t == 30 && n >= 16) {
        int a = d[11] == 1 && !d[3];  // as in Samsung's SleepDetectorHandler: 1 asleep, 0 awake,
                                      // byte 3 = awake by force
        if (a && !out) waits = 0;
        if (a != asleep) {
            asleep = a;
            edge = p = 1;
            // silence counts from here, not from a packet of an earlier sleep
            if (a) last31 = now(CLOCK_BOOTTIME);
        }
        if (a != said) {
            said = a;
            saidAt = now(CLOCK_BOOTTIME);
            p = 1;
        }
    }
    // the analyzer only sends while asleep: a packet that is no answer to a flush means asleep,
    // even if the message about it was missed
    if (code == 1 && t == 31 && n >= 8 && !(d[5] & 1) && !asleep && (!out || missed)) {
        if (!out) waits = 0;
        asleep = 1;
        edge = p = 1;
        if (!said) {
            said = 1;
            saidAt = now(CLOCK_BOOTTIME);
        }
    }
    if (code == 1 && !out && asleep && (t == 30 || t == 31) &&
        waits + 12 + n <= (int)sizeof wait_) {
        uint16_t l = n;
        wait_[waits] = 'D';
        wait_[waits + 1] = t;
        memcpy(wait_ + waits + 2, &l, 2);
        memcpy(wait_ + waits + 4, &w, 8);
        memcpy(wait_ + waits + 12, d, n);
        waits += 12 + n;
    }
    put(code == 1 ? 'D' : 'M', t, w, d, n);
    if (code == 1 && t == 31) {
        n31++;
        last31 = now(CLOCK_BOOTTIME);
    }
    if (code == 1 && t == 36 && n >= 12 && d[4] != 2) n36 += d[10] | d[11] << 8;
    if (code == 2 && t == 13) reset = p = 1;
    pthread_mutex_unlock(&mu);
    if (p) poke();
}
static ll zone, clockAt, ahead;  // ahead: UTC minus time since boot when the chip last got the time
static ll offset(void) {
    time_t x = now(CLOCK_REALTIME) / 1000;
    struct tm l;
    tzset();
    localtime_r(&x, &l);
    return l.tm_gmtoff * 1000LL;
}
/** UTC and time since boot of the same moment. Read again if something came between, such as the
 * watch falling asleep: else that would look like a changed clock. */
static void clocks(ll* utc, ll* boot) {
    ll before;
    do {
        before = now(CLOCK_BOOTTIME);
        *utc = now(CLOCK_REALTIME);
        *boot = now(CLOCK_BOOTTIME);
    } while (*boot - before >= 500);  // two such reads differ by less than the 1000 in moved()
}
/** The kernel also reports a changed clock at every waking from sleep; true only if it really
 * moved. */
static int moved(void) {
    ll w, b;
    clocks(&w, &b);
    ll d = w - b - ahead;
    return d > 1000 || d < -1000;
}
static int clockset(int say) {  // like stock's TimeSync.java
    ll w;
    clocks(&w, &clockAt);
    ahead = w - clockAt;
    time_t x = w / 1000;
    struct tm g;
    gmtime_r(&x, &g);
    int ms = w % 1000, z = zone = offset();
    uint8_t a[7] = {54, 14, g.tm_hour, g.tm_min, g.tm_sec, ms, ms >> 8},
            b[6] = {54, 55, z, z >> 8, z >> 16, z >> 24};
    int r = call(4, 12, 0, a, 7), q = call(4, 12, 0, b, 6);
    if (say || r || q)
        ev("clock sent %02d:%02d:%02d UTC, zone %d s: %d %d", g.tm_hour, g.tm_min, g.tm_sec,
           z / 1000, r, q);
    return r ? r : q;
}
static int light;      // 36 on
static int told = -1;  // the screen state the chip has
/** Tells the chip a new screen state. If Android's is not known: "off" while the blood oxygen light
 * is on, as in v14. */
static void screen(void) {
    int l = lit < 0 ? !light : lit;
    if (l == told) return;
    uint8_t a[4] = {180, 13, l ? 30 : 32, 0};
    int r = call(4, 12, 0, a, 4);
    if (r) {
        ev("screen %d: %d", l, r);
        return;
    }
    told = l;
    if (!l) clockset(0);
}
/** The other states stock tells the chip (TimeSync.java, PowerSave.java, Position.java): Bedtime,
 * Battery Saver, button side and wrist. all: after a start or reset. Not sent, because Pixel has
 * nothing like it and stock's default is what the chip starts with: exercise stamina mode (49),
 * limited health features (51). */
static void device(int all) {
    static int had[4] = {-1, -1, -1, -1};
    int v[4];
    if (!device_(v)) return;
    if (all)
        for (int k = 0; k < 4; k++) had[k] = -1;
    if (!memcmp(v, had, sizeof v)) return;
    uint8_t a[3] = {54, 41, v[0]}, b[3] = {54, 48, v[1]}, c[4] = {54, 15, v[2], v[3]};
    int r = 0;
    if (v[0] != had[0]) r |= call(4, 12, 0, a, 3);
    if (v[1] != had[1]) r |= call(4, 12, 0, b, 3);
    if (v[2] != had[2] || v[3] != had[3]) r |= call(4, 12, 0, c, 4);
    ev("state sent: bedtime %d, saver %d, button side %d, wrist %d: %d", v[0], v[1], v[2], v[3], r);
    if (!r) memcpy(had, v, sizeof v);
}
static void pause_(int s) {
    for (int k = 0; k < 10 * s; k++) {
        napms(100);
        screen();
    }
}  // the screen must not wait for this
static void flush_(int t, uint8_t v) {
    int r = call(3, CID, t, &v, 1);
    if (r) ev("flush %d: %d", t, r);
}
#ifndef SIM
static char* hand;
#endif
static uint8_t body[4];
static int bodySent;
/** The body profile (cm, kg, years, 1 male 2 female) to Samsung's common sensor (255), command 0;
 * only if it is new, or always after the chip has forgotten it. */
static void profile(int always) {
    char p[250];
    uint8_t b[6];
    snprintf(p, 250, "%s/profile", hand);
    int f = open(p, O_RDONLY);
    if (f < 0) return;
    int n = read(f, b, 6);
    close(f);
    if (n != 4 || b[0] < 50 || b[1] < 20 || !b[2] || b[2] > 120 || b[3] < 1 || b[3] > 2 ||
        (!always && bodySent && !memcmp(b, body, 4)))
        return;
    uint8_t c[5] = {0, b[0], b[1], b[2], b[3]};
    int r = call(3, CID, 255, c, 5);
    memcpy(body, b, 4);
    bodySent = !r;
    ev("body profile sent: %d", r);
}
static int warm;  // 50 on
/** Skin temperature. Samsung's SkinTempSensor: command 3 = mode, 2 = continuous (one value a
 * minute); command 1 = hand over what is waiting. */
static void warmth(int on) {
    if (on == warm) return;
    if (!on) {
        flush_(50, 1);
        pause_(1);
    }
    int r = call(on ? 1 : 2, CID, 50, 0, 0), q = 0;
    warm = on;
    if (on) {
        uint8_t m[2] = {3, 2};
        q = call(3, CID, 50, m, 2);
    }
    ev("skin temperature %s: %d %d", on ? "on" : "off", r, q);
}
/** What Fitbit wants, from the shim: bit 0 blood oxygen, bit 2 skin temperature. No file: nothing.
 * The Pixel's chip measures neither unless asked. */
static int want(void) {
    char p[250];
    uint8_t b = 0;
    snprintf(p, 250, "%s/want", hand);
    int f = open(p, O_RDONLY);
    if (f < 0) return 0;
    if (read(f, &b, 1) != 1) b = 0;
    close(f);
    return b;
}
/** Blood oxygen and skin temperature: on = as far as they are wanted; call it again to follow a
 * change. */
static void oxygen(int on) {
    int w = on ? want() : 0;
    warmth(w >> 2 & 1);
    on = w & 1;
    if (on == light) return;
    if (!on) {
        flush_(36, 3);
        pause_(4);
    }
    int r = call(on ? 1 : 2, CID, 36, 0, 0);
    light = on;
    ev("blood oxygen %s: %d, battery %d", on ? "on" : "off", r, bat());
    screen();
}
static int subscribe(void) {  // after a start, a restart of the service or a reset of the chip
    int r = link_();
    if (r) return r;
    told = -1;
    clockset(1);
    screen();
    device(1);
    int a = call(1, CID, 30, 0, 0), b = call(1, CID, 31, 0, 0);
    ev("listening: %d %d", a, b);
    profile(1);
    if (light || warm) {
        light = warm = 0;
        oxygen(1);
    }
    return a ? a : b;
}
static char part[200];
static ll begun;
/** Cuts a half-written record off the end. @return wall time of the last whole record, 0 if there
 * is none */
static ll repair(void) {
    int f = open(part, O_RDWR);
    if (f < 0) return 0;
    ll w = 0;
    off_t o = 0, z = lseek(f, 0, SEEK_END);
    uint8_t h[12];
    while (o + 12 <= z && pread(f, h, 12, o) == 12) {
        int l = h[2] | h[3] << 8;
        if (o + 12 + l > z || !strchr("DME", h[0]) || !h[0]) break;
        memcpy(&w, h + 4, 8);
        o += 12 + l;
    }
    if (o < z) {
        ev("cut %ld bytes", (long)(z - o));
        (void)!ftruncate(f, o);
    }
    close(f);
    return w;
}
static void openpart(const char* mode) {
    FILE* f = fopen(part, mode);
    if (!f) {
        ev("cannot open %s: %d", part, errno);
        return;
    }
    pthread_mutex_lock(&mu);
    fseek(f, 0, SEEK_END);
    fsize = ftell(f);
    out = f;
    n31 = n36 = 0;
    last31 = now(CLOCK_BOOTTIME);
    if (mode[0] == 'w') {
        fwrite(wait_, 1, waits, f);
        fsize += waits;
    }
    waits = 0;
    pthread_mutex_unlock(&mu);
    begun = now(CLOCK_BOOTTIME);
}
static int ends(const char* n, const char* e) {
    size_t a = strlen(n), b = strlen(e);
    return a > b && !strcmp(n + a - b, e);
}
static void prune(void) {  // also nights nobody has fetched, the oldest first; names sort by time
    for (;;) {
        DIR* d = opendir(hand);
        if (!d) return;
        struct dirent* e;
        char old[64] = "";
        int n = 0;
        while ((e = readdir(d)))
            if ((ends(e->d_name, ".sent") || ends(e->d_name, ".bad") || ends(e->d_name, ".night") ||
                 ends(e->d_name, ".work")) &&
                e->d_name[0] >= '0' && e->d_name[0] <= '9' && strlen(e->d_name) < 60) {
                n++;
                if (!old[0] || strcmp(e->d_name, old) < 0) strcpy(old, e->d_name);
            }
        closedir(d);
        if (n <= KEEP) return;
        char p[300];
        snprintf(p, 300, "%s/%s", hand, old);
        if (unlink(p)) return;
        ev("deleted old night %s", old);
    }
}
/** Hands the recorded file over and stays awake until the shim has taken it (at most 2 min; it
 * looks again by itself later). */
static void deliver(void) {
    pthread_mutex_lock(&mu);
    if (out) {
        fclose(out);
        out = 0;
    }
    pthread_mutex_unlock(&mu);
    uint8_t h[12];
    ll w = 0;
    int f = open(part, O_RDONLY);
    if (f < 0) return;
    if (read(f, h, 12) == 12) memcpy(&w, h + 4, 8);
    fsync(f);
    close(f);
    struct stat z;
    if (!w || stat(part, &z)) {
        unlink(part);
        return;
    }
    time_t x = w / 1000;
    struct tm m;
    localtime_r(&x, &m);
    char b[250], p[260], q[260];
    strftime(q, 40, "%Y%m%d-%H%M%S", &m);
    snprintf(b, 250, "%s/%s", hand, q);
    snprintf(p, 260, "%s.night", b);
    snprintf(q, 260, "%s.sent", b);
    if (!access(p, F_OK) || !access(q, F_OK)) {
        ev("%s exists already", p);
        snprintf(p, 260, "%s-%lld.night", b, now(CLOCK_REALTIME) / 1000);
        snprintf(q, 260, "%.*s.sent", (int)strlen(p) - 6, p);
    }
    int r = give(part);
    if (r) {
        ev("owner or label not set: %d, not handed over", errno);
        return;
    }  // the shim could not take it
    if (rename(part, p)) {
        ev("hand-over failed: %d", errno);
        return;
    }
    ev("handed over %s, %ld bytes", p, (long)z.st_size);
    char z_[262];
    snprintf(z_, 262, "%.*s.bad", (int)strlen(p) - 6, p);
    int k = 0;
    while (k < 120 && access(q, F_OK) && access(z_, F_OK) && !quit) {
        nap(1);
        k++;
    }
    ev("shim: %s after %d s",
       !access(q, F_OK)    ? "sent"
       : !access(z_, F_OK) ? "not used"
                           : "not yet",
       k);
    prune();
}

/** Passes "asleep" and "awake" on to R930Hub.java, and that the watch is worn again after 30 s or
 * more. It deletes the file when it has it; till then the watch stays awake (2 s at most). */
static void bedtime(int a, int again) {
    char p[300], q[300];
    snprintf(p, 300, "%s/hub/state", hand);
    snprintf(q, 300, "%s/hub/new", hand);
    FILE* f = fopen(q, "w");
    if (!f) return;  // no R930Hub: an older shim
    fprintf(f, "%d %d\n", a, again);
    int r = fclose(f) || give(q) || rename(q, p);
    int k = 0;
    while (!r && k < 40 && !access(p, F_OK) && !quit) {
        napms(50);
        k++;
    }
    ev("bedtime: %s%s, %s", a ? "asleep" : "awake", again ? ", worn again" : "",
       r        ? "not handed over"
       : k < 40 ? "taken"
                : "not taken yet");
}

int main(int c, char** v) {
    setvbuf(stdout, 0, _IOLBF, 0);
    if (c < 3) return puts("usage: r930night <work dir> <hand-over dir>"), 1;
    hand = v[2];
    mkdir(v[1], 0755);
    snprintf(part, 200, "%s/cur.part", v[1]);
    char p[200];
    snprintf(p, 200, "%s/pid", v[1]);
    int pf = open(p, O_RDWR | O_CREAT, 0644);
    struct flock fl = {.l_type = F_WRLCK};
    if (fcntl(pf, F_SETLK, &fl)) return puts("already running"), 1;
    (void)!ftruncate(pf, 0);
    dprintf(pf, "%d\n", getpid());
    if (init_()) return puts("symbols missing"), 1;
    evfd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    int day = timerfd_create(CLOCK_BOOTTIME, TFD_NONBLOCK),
        alarm_ = timerfd_create(CLOCK_BOOTTIME_ALARM, TFD_NONBLOCK), set = clockfd(),
        ep = epoll_create1(0);
#ifndef SIM
    if (alarm_ < 0) return perror("alarm timer"), 1;
#else
    alarm_ = timerfd_create(CLOCK_BOOTTIME, TFD_NONBLOCK);
#endif
    int fds[4] = {evfd, day, alarm_, set};
    for (int k = 0; k < 4; k++) {
        struct epoll_event e = {.events = EPOLLIN | (k == 1 || k == 3 ? 0 : EPOLLWAKEUP),
                                .data.fd = fds[k]};
        epoll_ctl(ep, EPOLL_CTL_ADD, fds[k], &e);
    }
    struct sigaction sa = {.sa_handler = onsig};
    sigaction(SIGTERM, &sa, 0);
    sigaction(SIGINT, &sa, 0);
    signal(SIGHUP, SIG_IGN);
    signal(SIGPIPE, SIG_IGN);
    arm(day, MIN_);  // does not wake the watch
    ev("r930night, battery %d", bat());
    lock(1);
    int linked = !subscribe();
    if (linked && once()) {
        uint8_t b[4] = {53, 54, 1, 0};
        call(4, 12, 0, b, 4);
    }  // boot finished, as stock's IntentActionLazyBootCompleted.java
    ll w = repair(), woke = 0, chg = 0, off = 0, slow = 0;
    int low = 0;
    if (w) {
        ll age = now(CLOCK_REALTIME) - w;
        if (age >= 0 && age < RESUME && !charging() && worn()) {
            openpart("ab");
            pthread_mutex_lock(&mu);
            asleep = 1;
            edge = 0;
            pthread_mutex_unlock(&mu);
            ev("continuing the night, gap %lld s", age / 1000);
            oxygen(1);
            arm(alarm_, 5 * MIN_);
        } else {
            ev("finishing the last night, %lld min old", age / MIN_);
            deliver();
        }
    }
    gave = said = asleep;
    offAt = worn() ? 0 : now(CLOCK_BOOTTIME);
    {
        char b[300];
        snprintf(b, 300, "%s/hub/state", hand);
        unlink(b);
    }  // of the last start of the watch
    watch_();
    lock(0);
    for (;;) {
        struct epoll_event e[4];
        int n = epoll_wait(ep, e, 4, -1), timer = 0;
        if (n < 0 && errno != EINTR) break;
        int other = n < 1, jump = 0;
        for (int k = 0; k < n; k++)
            if (e[k].data.fd != set)
                other = 1;
            else if (clockevent(set))
                jump = moved();
        if (!other && !jump)
            continue;  // only woken from sleep: no wake lock, no message, no log line
        lock(1);
        for (int k = 0; k < n; k++)
            if (e[k].data.fd != set) {
                uint64_t x;
                (void)!read(e[k].data.fd, &x, 8);
                if (e[k].data.fd == day || e[k].data.fd == alarm_) timer = 1;
            }
        if (jump) {
            ev("the clock was set");
            clockset(1);
        }
        screen();
        if (changed) {
            changed = 0;
            timer = 1;
            device(0);
        }
        pthread_mutex_lock(&mu);
        int a = asleep, g = edge, z = reset;
        edge = reset = 0;
        if (a) missed = 0;
        ll l31 = last31;
        if (out) fflush(out);
        pthread_mutex_unlock(&mu);
        ll t = now(CLOCK_BOOTTIME);
        const char* why = 0;
        if (quit) break;
        if (z) {
            ev("the chip was reset");
            linked = !subscribe();
        }
        pthread_mutex_lock(&mu);
        if (said && timer && t - last31 > SILENT && t - saidAt > SILENT) said = 0;
        int b_ = said;
        pthread_mutex_unlock(&mu);
        int again = 0;
        if (!worn()) {
            if (!offAt) offAt = t;
        } else {
            again = offAt && t - offAt >= OFF_AGAIN;
            offAt = 0;
        }
        if (b_ != gave || again) {
            gave = b_;
            bedtime(b_, again);
        }
        if (g && a) {
            if (!out && (off_() || charging() || !worn() || freekb(v[1]) < FREE_START)) {
                ev("asleep, but not recorded: switched off %d, charging %d, worn %d, %lld KB free",
                   off_(), charging(), worn(), freekb(v[1]));
                pthread_mutex_lock(&mu);
                asleep = 0;
                pthread_mutex_unlock(&mu);
                lock(0);
                continue;
            }
            if (!out) {
                openpart("wb");
                if (!out) {
                    pthread_mutex_lock(&mu);
                    asleep = 0;
                    pthread_mutex_unlock(&mu);
                    lock(0);
                    continue;
                }
                low = 0;
                chg = off = 0;
                ev("asleep, battery %d, wanted %d", bat(), want());
                arm(alarm_, 5 * MIN_);
                slow = 1;
            } else
                ev("asleep again");
            woke = 0;
            if (!low) oxygen(1);
        }
        if (g && !a && out) {
            ev("awake");
            flush_(31, 0);
            oxygen(0);
            woke = t;
        }
        if (timer) {
            if (!linked || !alive()) {
                ev("sensor service gone");
                linked = !subscribe();
            }
            profile(0);
            if (offset() != zone || t - clockAt > 12 * 60 * MIN_) clockset(1);
            if (out) {
                int ch = charging(), wo = worn(), b = bat();
                chg = !ch ? 0 : chg ? chg : t;
                off = wo ? 0 : off ? off : t;
                if (a && !woke && t - l31 > SILENT) {
                    ev("no sleep packets for 35 min, taken as awake");
                    pthread_mutex_lock(&mu);
                    asleep = 0;
                    missed = 1;
                    pthread_mutex_unlock(&mu);
                    oxygen(0);
                    woke = t;
                }
                if (!low && b >= 0 && b <= 15) {
                    low = 1;
                    ev("battery %d", b);
                    oxygen(0);
                }
                if (a && !woke && !low)
                    oxygen(1);  // Fitbit may start or stop asking during the night
                if (chg && t - chg >= CHARGE_END)
                    why = "on the charger";
                else if (off && t - off >= OFF_END)
                    why = "off the wrist";
                else if (woke && t - woke >= AWAKE_END)
                    why = "awake";
                else if (t - begun >= LONGEST)
                    why = "16 h";
                else if (fsize >= MAXF)
                    why = "file full";
                else if (freekb(v[1]) < FREE_STOP)
                    why = "storage low";
            }
        }
        if (why) {
            flush_(31, 0);
            oxygen(0);
            pause_(2);
            ev("night over (%s): %d sleep packets, %d s of blood oxygen, battery %d", why, n31, n36,
               bat());
            arm(alarm_, 0);
            deliver();
            woke = chg = off = 0;
            pthread_mutex_lock(&mu);
            asleep = edge = missed = said = 0;
            pthread_mutex_unlock(&mu);
            slow = 0;
            if (gave) {
                gave = 0;
                bedtime(0, 0);
            }
        } else if (out) {
            int s_ = !(woke || chg || off);
            if (s_ != slow) {
                slow = s_;
                arm(alarm_, s_ ? 5 * MIN_ : MIN_);
            }
        }
        lock(0);
    }
    ev("stopped");
    oxygen(0);
    lit = 1;
    screen();  // nobody would tell the chip when the screen goes on
    call(2, CID, 31, 0, 0);
    call(2, CID, 30, 0, 0);
    lock(0);  // an open night stays in cur.part and is continued or finished by the next start
    pthread_mutex_lock(&mu);
    if (out) {
        fclose(out);
        out = 0;
    }
    pthread_mutex_unlock(&mu);
    return 0;
}
