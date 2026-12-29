// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Keeps Samsung's low-power off-body detector (type 69659) on, which the heart rate sensor needs
// (HANDOFF section 23). Runs until something it depends on restarts, then exits; init (or keep.sh
// in the live test) starts it again:
//  - Android's interface: the event channel to the sensor service hangs up
//  - the sensor driver service: its init.svc property changes
// Publishes the wrist state as debug.r930.worn (1 or 0), on which r930night waits; never set = not
// known yet. Sleeps otherwise; no polling. Events must be read, because this is a wake-up sensor
// (unread events hold a wakelock).
#include <android/log.h>
#include <android/looper.h>
#include <android/sensor.h>
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <sys/system_properties.h>
#include <unistd.h>
#define HAL "init.svc.vendor.sensors-hal-multihal"
#define LOG(...)                                                      \
    do {                                                              \
        __android_log_print(ANDROID_LOG_INFO, "r930hr", __VA_ARGS__); \
        printf(__VA_ARGS__);                                          \
        putchar('\n');                                                \
    } while (0)
static const prop_info* hal;
static uint32_t seen;
static void val(void* c, const char* n, const char* v, uint32_t s) {
    strlcpy(c, v, PROP_VALUE_MAX);
}
static void* watch(void* x) {
    char v[PROP_VALUE_MAX];
    uint32_t n = seen;
    if (!__system_property_wait(hal, seen, &n, 0)) {
        LOG("property wait failed");
        _exit(10);
    }
    for (int i = 0; i < 30; i++) {
        __system_property_read_callback(hal, val, v);
        if (!strcmp(v, "running")) break;
        sleep(1);
    }
    LOG("sensor driver restarted (now %s), starting over", v);
    sleep(3);
    _exit(0);
}
int main(void) {
    setvbuf(stdout, 0, _IOLBF, 0);
    hal = __system_property_find(HAL);
    if (!hal) {
        LOG("no %s", HAL);
        return 1;
    }
    seen = __system_property_serial(hal);  // before registering, so a restart in between is noticed
    pthread_t t;
    if (pthread_create(&t, 0, watch, 0)) {
        LOG("no thread");
        return 2;
    }
    ASensorManager* m = ASensorManager_getInstanceForPackage("com.android.shell");
    if (!m) {
        LOG("no sensor manager");
        return 3;
    }
    ASensorList l;
    int n = ASensorManager_getSensorList(m, &l);
    const ASensor* s = 0;
    for (int i = 0; i < n; i++)
        if (ASensor_getType(l[i]) == 69659) s = l[i];
    if (!s) {
        LOG("detector not found among %d sensors", n);
        return 4;
    }
    ALooper* lo = ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
    ASensorEventQueue* q = ASensorManager_createEventQueue(m, lo, 1, 0, 0);
    if (!q) {
        LOG("no event queue");
        return 5;
    }
    int r = ASensorEventQueue_registerSensor(q, s, 200000, 0);
    if (r < 0) {
        LOG("enable failed: %d", r);
        return 6;
    }
    LOG("on: %s", ASensor_getName(s));
    for (;;) {
        int fd, ev = 0;
        void* d;
        int id = ALooper_pollOnce(-1, &fd, &ev, &d);
        if (id == ALOOPER_POLL_ERROR ||
            (ev & (ALOOPER_EVENT_HANGUP | ALOOPER_EVENT_ERROR | ALOOPER_EVENT_INVALID))) {
            LOG("sensor service gone (%d, 0x%x), starting over", id, ev);
            return 0;
        }
        ASensorEvent e;
        ssize_t g;
        while ((g = ASensorEventQueue_getEvents(q, &e, 1)) > 0) {
            __system_property_set("debug.r930.worn", e.data[0] > 0 ? "1" : "0");
            LOG("%s", e.data[0] > 0 ? "on wrist (1)" : "off wrist (0)");
        }
        if (g < 0 && g != -EAGAIN) {
            LOG("read failed: %d, starting over", (int)g);
            return 0;
        }
    }
}
