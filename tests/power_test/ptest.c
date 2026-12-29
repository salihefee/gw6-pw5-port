// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// R930: what do heart rate and blood oxygen cost? (HANDOFF 35.15). Root, live test, about 12
// minutes on the wrist, off the charger.
//   ptest check            only looks (service, wrist, charger, screen), changes nothing
//   ptest run <csv>        12 blocks of 60 s: N none, H heart rate, B heart rate + blood oxygen;
//   then restores ptest restore          blood oxygen (our client only) off, heart rate continuous
//   (the driver's mode 101), wake lock off
// Heart rate goes on and off by the driver's own bytes (sendRemoveCommand, sendContinousModeAddCmd)
// through message 12, which passes them to the chip unchanged; so the driver and Android notice
// nothing. Never registers as listener: that single place belongs to r930night.
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#define ME 932  // client number; r930night is 931
#define LOCK "r930ptest"
#ifdef SIM
#define SEC 0.01
#define R "sim/"
#else
#define SEC 1.0
#define R "/"
#endif
#define BAT R "sys/class/power_supply/battery/"
static const char plan[] = "NHBBHNNHBBHN";
static volatile sig_atomic_t quit;
static void onsig(int x) {
    (void)x;
    quit = 1;
}
static double up(void) {
    struct timespec t;
    clock_gettime(CLOCK_BOOTTIME, &t);
    return (t.tv_sec + t.tv_nsec / 1e9) / SEC;
}
static void nap(double s) {
    s *= SEC;
    struct timespec t = {(time_t)s, (long)((s - (time_t)s) * 1e9)};
    nanosleep(&t, 0);
}
static int text(const char* f, char* b, int z) {
    int h = open(f, O_RDONLY);
    b[0] = 0;
    if (h < 0) return -1;
    int n = read(h, b, z - 1);
    close(h);
    b[n > 0 ? n : 0] = 0;
    return n;
}
static int num(const char* f, int* v) {
    char b[32];
    if (text(f, b, 32) <= 0) return -1;
    *v = atoi(b);
    return 0;
}
static int put(const char* f, const char* s) {
    int h = open(f, O_WRONLY);
    if (h < 0) return -1;
    int n = write(h, s, strlen(s));
    close(h);
    return n > 0 ? 0 : -1;
}
static int worn(void) {  // last wrist line of hrkeep's log; unlike r930night, unknown is NOT worn
    char b[401];
    int h = open(R "data/local/tmp/r930hr/hr.log", O_RDONLY);
    if (h < 0) return 0;
    off_t z = lseek(h, 0, SEEK_END);
    lseek(h, z > 400 ? z - 400 : 0, SEEK_SET);
    int n = read(h, b, 400);
    close(h);
    b[n > 0 ? n : 0] = 0;
    char *a = 0, *c = 0, *p = b;
    while ((p = strstr(p, "on wrist"))) a = p++;
    p = b;
    while ((p = strstr(p, "off wrist"))) c = p++;
    return a && a > c;
}
static int onbattery(void) {
    char b[32];
    return text(BAT "status", b, 32) > 0 && !strncmp(b, "Discharging", 11);
}
#ifdef SIM
#include "sim.c"
#else
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/binder_status.h>
#include <dlfcn.h>
#include <sys/system_properties.h>
#define D "vendor.samsung.semsensorservices.ISemSensorServices"
static AIBinder* s;
static void* cr(void* a) {
    return a;
}
static void de(void* a) {
    (void)a;
}
static binder_status_t none(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    return STATUS_UNKNOWN_TRANSACTION;
}
static int connect_(void) {
    void* h = dlopen("libbinder_ndk.so", RTLD_NOW);
    AIBinder* (*chk)(const char*) = h ? dlsym(h, "AServiceManager_checkService") : 0;
    if (!chk) return -1;
    s = chk(D "/default");
    if (!s) return -2;
    return AIBinder_associateClass(s, AIBinder_Class_define(D, cr, de, none)) ? AIBinder_ping(s)
                                                                              : -3;
}
// code 1 enable(client,type,null) 2 disable(client,type) 4 setDataMessage(id,bytes); as in
// r930night.c
static int call(int code, int a, int b, const uint8_t* p, int n) {
    AParcel *i, *o = 0;
    int r = AIBinder_prepareTransaction(s, &i);
    if (r) return r;
    AParcel_writeInt32(i, a);
    if (code == 4)
        AParcel_writeByteArray(i, (const int8_t*)p, n);
    else {
        AParcel_writeInt32(i, b);
        if (code == 1) AParcel_writeInt32(i, 0);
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
static int screen(void) {
    char b[PROP_VALUE_MAX] = "";
    return __system_property_get("debug.tracing.screen_state", b) > 0 ? atoi(b) : -1;
}  // 1 off 2 on 3 doze 4 doze suspended
#endif
static int hr = 1, ox;  // what we last asked for; the driver's own state is heart rate on
static int heart(int on) {
    static const uint8_t add[3] = {0x37, 0x2e, 0}, rem[2] = {0x38, 0x2e};
    if (on == hr) return 0;
    int r = on ? call(4, 12, 0, add, 3) : call(4, 12, 0, rem, 2);
    if (!r) hr = on;
    return r;
}
static int oxygen(int on) {
    if (on == ox) return 0;
    int r = call(on ? 1 : 2, ME, 36, 0, 0);
    if (!r) ox = on;
    return r;
}
static int restore(void) {  // tries everything, repeats what fails
    int a = 1, b = 1, i;
    for (i = 0; i < 5 && (a || b); i++) {
        if (i) nap(1);
        if (a) {
            ox = 1;
            a = oxygen(0);
        }
        if (b) {
            hr = 0;
            b = heart(1);
        }
    }
    put(R "sys/power/wake_unlock", LOCK);
    printf("restored: blood oxygen off %d, heart rate continuous %d\n", a, b);
    return a || b;
}
static const char* bad(void) {
    int c = 0;
    if (!onbattery()) return "on the charger";
    if (!worn()) return "not on the wrist";
    if (num(BAT "capacity", &c) || c < 20) return "battery under 20 %";
    return 0;
}
int main(int n, char** v) {
    setvbuf(stdout, 0, _IOLBF, 0);
    if (n < 2) return 2;
    int r = connect_();
    if (r) {
        printf("no sensor service: %d\n", r);
        return 1;
    }
    if (!strcmp(v[1], "restore")) return restore();
    const char* w = bad();
    int c = 0;
    num(BAT "capacity", &c);
    printf("service ok, battery %d, screen %d, %s\n", c, screen(), w ? w : "ready");
    if (!strcmp(v[1], "check")) return w ? 3 : 0;
    if (strcmp(v[1], "run") || n < 3) return 2;
    if (w) return 3;
    FILE* f = fopen(v[2], "w");
    if (!f) {
        perror(v[2]);
        return 1;
    }
    struct sigaction a = {.sa_handler = onsig};
    sigaction(SIGTERM, &a, 0);
    sigaction(SIGINT, &a, 0);
    sigaction(SIGHUP, &a, 0);
    if (put(R "sys/power/wake_lock", LOCK " 900000000000")) {
        printf("no wake lock: %d\n", errno);
        fclose(f);
        return 1;
    }  // ends by itself after 15 min
    fprintf(f, "up,block,state,into,now_ua,volt,screen\n");
    w = 0;
    for (int b = 0; plan[b] && !w; b++) {
        char p = plan[b];
        int x = heart(p != 'N'), y = oxygen(p == 'B');
        double t0 = up(), t;
        printf("%.0f block %d %c: %d %d\n", t0, b, p, x, y);
        if (x || y) {
            w = "a sensor command failed";
            break;
        }
        while ((t = up()) < t0 + 60) {
            int i = 0, u = 0;
            if (num(BAT "batt_current_ua_now", &i) || num(BAT "voltage_now", &u)) {
                w = "gauge unreadable";
                break;
            }
            fprintf(f, "%.2f,%d,%c,%.2f,%d,%d,%d\n", t, b, p, t - t0, i, u, screen());
            if ((w = quit ? "stopped" : bad())) break;
            nap(.5);
        }
        fflush(f);
    }
    fclose(f);
    r = restore();
    printf("%s\n", w ? w : "complete");
    return r ? 1 : w ? 4 : 0;
}
