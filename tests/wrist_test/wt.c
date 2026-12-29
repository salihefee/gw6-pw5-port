// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Test only: records Samsung's "wrist down" sensor (69655) and the tilt sensor (26) with the screen
// state. Changes nothing, ends by itself.
#include <android/looper.h>
#include <android/sensor.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/system_properties.h>
#include <time.h>
static void line(const char* w, float v, int64_t ts) {
    struct timespec r, b;
    clock_gettime(CLOCK_REALTIME, &r);
    clock_gettime(CLOCK_BOOTTIME, &b);
    struct tm t;
    localtime_r(&r.tv_sec, &t);
    char s[PROP_VALUE_MAX] = "?";
    __system_property_get("debug.tracing.screen_state", s);
    double late = ts ? (b.tv_sec * 1e9 + b.tv_nsec - ts) / 1e6 : 0;
    printf("%02d:%02d:%02d.%03ld %s value=%.1f delay=%.0fms screen=%s\n", t.tm_hour, t.tm_min,
           t.tm_sec, r.tv_nsec / 1000000, w, v, late, s);
}
int main(int c, char** a) {
    setvbuf(stdout, 0, _IOLBF, 0);
    int secs = c > 1 ? atoi(a[1]) : 600;
    ASensorManager* m = ASensorManager_getInstanceForPackage("com.android.shell");
    if (!m) return 1;
    ASensorList l;
    int n = ASensorManager_getSensorList(m, &l);
    ALooper* lo = ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
    ASensorEventQueue* q = ASensorManager_createEventQueue(m, lo, 1, 0, 0);
    if (!q) return 2;
    int got = 0;
    for (int i = 0; i < n; i++) {
        int t = ASensor_getType(l[i]);
        if (t != 69655 && t != 26) continue;
        int d = ASensor_getMinDelay(l[i]);
        if (d < 200000) d = 200000;
        int r = ASensorEventQueue_registerSensor(q, l[i], d, 0);
        printf("register %s type=%d wake=%d mode=%d result=%d\n", ASensor_getName(l[i]), t,
               ASensor_isWakeUpSensor(l[i]), ASensor_getReportingMode(l[i]), r);
        got += r >= 0;
    }
    if (!got) return 3;
    line("start", 0, 0);
    struct timespec s, k;
    clock_gettime(CLOCK_BOOTTIME, &s);
    for (;;) {
        clock_gettime(CLOCK_BOOTTIME, &k);
        if (k.tv_sec - s.tv_sec >= secs) break;
        ALooper_pollOnce(5000, 0, 0, 0);
        ASensorEvent e;
        while (ASensorEventQueue_getEvents(q, &e, 1) > 0)
            line(e.type == 26 ? "TILT(raised)" : "WRIST_DOWN", e.data[0], e.timestamp);
    }
    line("end", 0, 0);
    return 0;  // leaving closes the queue and switches the sensors off
}
