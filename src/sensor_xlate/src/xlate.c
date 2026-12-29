// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Sensor translator (HANDOFF A9 point 1). Sits between Android's sensor service and Samsung's
// driver sensors.default.so. Samsung reports "raised" on the tilt sensor (type 26, value 1) and
// "turned away" on a sensor of its own (type 69655). Pixel software expects both on type 26: 1 =
// raised, 0 = turned away, and asks for a variant that does not wake the watch when Tilt-to-wake is
// off. This library:
//  - switches "turned away" on together with type 26, as Samsung's software does (always on, 1 s
//  rate, does not wake the watch)
//  - passes it on as type 26, value 0
//  - offers the missing variant of type 26 that does not wake the watch
// Everything else goes straight to the driver. How: the driver's object gets a copy of its function
// table with the few functions below replaced. Before that, every function is compared with the
// driver's exported symbols. Anything unexpected: the driver is returned untouched and works as
// without this library.
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "r930sens", __VA_ARGS__)
#define DRIVER "sensors.default.so"
#define T_TILT 26
#define T_DOWN 69655
#define F_WAKE 1u
#define RATE_NS 1000000000LL
#define QUIET 0x1000  // number of our variant, far outside the driver's own (up to 0x53)

typedef struct {
    int32_t version, sensor, type, reserved;
    int64_t ts;
    union {
        float f[16];
        struct {
            int32_t what, sensor;
        } meta;
    } u;
    uint32_t flags, rest[3];
} event_t;
typedef struct {
    const char* p;
    uint32_t pad;
    uint32_t len;
    uint8_t own, pad2[3];
} hstr;  // hidl_string
typedef struct {
    int32_t handle, pad;
    hstr name, vendor;
    int32_t version, type;
    hstr type_name;
    float range, res, power;
    int32_t min_delay;
    uint32_t fifo_res, fifo_max;
    hstr perm;
    int32_t max_delay;
    uint32_t flags;
} info_t;  // V2_1::SensorInfo
typedef struct {
    info_t* p;
    uint32_t pad;
    uint32_t n;
    uint8_t own, pad2[3];
} hvec;  // hidl_vec<SensorInfo>
typedef struct func {
    void** vt;
} func;  // inside of std::function
typedef struct {
    uint32_t buf[4];
    func* f;
    uint32_t pad;
} stdfn;
_Static_assert(sizeof(event_t) == 0x68 && sizeof(hstr) == 16 && sizeof(info_t) == 0x70 &&
                       sizeof(hvec) == 16,
               "layout");
_Static_assert(offsetof(info_t, type) == 0x2c && offsetof(info_t, perm) == 0x58 &&
                       offsetof(info_t, flags) == 0x6c && offsetof(stdfn, f) == 0x10,
               "layout");
typedef uint64_t ret_t[8];  // room for Return<...>

typedef void (*list_f)(void*, void*, stdfn*);
typedef void (*act_f)(void*, void*, int32_t, uint32_t);
typedef void (*batch_f)(void*, void*, int32_t, int64_t, int64_t);
typedef void (*flush_f)(void*, void*, int32_t);
typedef void (*post_f)(void*, const event_t*, int32_t, uint32_t);
enum {
    P_ACT = 15,
    P_BATCH = 17,
    P_FLUSH = 18,
    P_LIST = 23,
    P_POST = 28,
    S_POST = 2,
    HEAD = 3,
    NP = 29,
    SHEAD = 2,
    NS = 3
};
static void *pt[HEAD + NP], *st[SHEAD + NS];
static list_f o_list;
static act_f o_act;
static batch_f o_batch;
static flush_f o_flush;
static post_f o_post;

static atomic_int h_tilt = -1, h_down = -1,
                  h_quiet = -1;  // sensor numbers; quiet = our variant that does not wake the watch
static atomic_bool on_tilt, on_down, on_quiet;  // what Android asked for and got
static bool down_ok;  // "turned away" as the driver last accepted it; under lock
static pthread_mutex_t lock =
        PTHREAD_MUTEX_INITIALIZER;  // switching only, never taken while delivering events
static atomic_int flushing;         // thread that is flushing our variant

static bool want(void) {
    return on_tilt || on_down || on_quiet;
}

// ---- sensor list: add the variant
static void on_list(func* self, hvec* in);
typedef struct {
    func base;
    stdfn* to;
} listcb;
static void unused(void) {
    LOG("unexpected call in the sensor list");
    abort();
}
static void* cb_vt[7] = {unused, unused, unused, unused, unused, unused, on_list};
static void give(stdfn* to, hvec* v) {
    ((void (*)(func*, hvec*))to->f->vt[6])(to->f, v);
}
static void on_list(func* self, hvec* in) {
    stdfn* to = ((listcb*)self)->to;
    const info_t *up = 0, *down = 0;
    int32_t top = 0;
    bool have = false;
    for (uint32_t i = 0; i < in->n; i++) {
        const info_t* s = &in->p[i];
        if (s->handle > top) top = s->handle;
        if (s->type == T_TILT) {
            if (s->flags & F_WAKE)
                up = s;
            else
                have = true;
        } else if (s->type == T_DOWN)
            down = s;
    }
    info_t* l;
    if (!up || !down || have || top >= QUIET || !(l = malloc((in->n + 1) * sizeof *l))) {
        LOG("list unchanged: tilt %d, down %d, variant %d", !!up, !!down, have);
        give(to, in);
        return;
    }
    memcpy(l, in->p, in->n * sizeof *l);
    info_t* q = &l[in->n];
    *q = *up;  // borrowed texts: the receiver copies them
    static const char name[] = "wrist_tilt_gesture non-wakeup";
    q->handle = QUIET;
    q->flags &= ~F_WAKE;
    q->name = (hstr){.p = name, .len = sizeof name - 1};
    hvec out = {.p = l, .n = in->n + 1};
    h_tilt = up->handle;
    h_down = down->handle;
    h_quiet = q->handle;
    LOG("tilt %d, turned away %d, variant %d", up->handle, down->handle, q->handle);
    give(to, &out);
    free(l);
}
static void x_list(void* ret, void* o, stdfn* cb) {
    if (!cb->f) {
        o_list(ret, o, cb);
        return;
    }
    listcb c = {{cb_vt}, cb};
    stdfn f = {.f = &c.base};
    o_list(ret, o, &f);
}

// ---- switching
static int32_t result(const void* ret) {
    return ((const int32_t*)ret)[6];
}  // Return<Result>: the value; 0 = OK
// Switches "turned away" to what is wanted now. down_ok is what the driver last accepted, so a
// refused switch is tried again next time.
static bool down_now(void* ret, void* o) {
    bool on = want();
    if (on && !down_ok) {
        ret_t r;
        o_batch(r, o, h_down, RATE_NS, 0);
    }
    o_act(ret, o, h_down, on);
    if (result(ret)) {
        LOG("turned away: switching %s refused (%d)", on ? "on" : "off", result(ret));
        if (on) down_ok = false;
        return false;
    }
    down_ok = on;
    return true;
}
static void x_act(void* ret, void* o, int32_t h, uint32_t en) {
    en = en & 0xff;
    if (h_quiet < 0 || (h != h_tilt && h != h_down && h != h_quiet)) {
        o_act(ret, o, h, en);
        return;
    }
    atomic_bool* mine = h == h_tilt ? &on_tilt : h == h_quiet ? &on_quiet : &on_down;
    pthread_mutex_lock(&lock);
    if (h == h_tilt) {  // raising works even if "turned away" is refused, so Android gets the tilt
                        // sensor's own answer
        o_act(ret, o, h, en);
        *mine = en && !result(ret);
        ret_t r;
        if (want() != down_ok) down_now(r, o);
    } else {
        *mine = en;
        if (!down_now(ret, o)) *mine = false;
    }
    pthread_mutex_unlock(&lock);
}
static void x_batch(void* ret, void* o, int32_t h, int64_t period, int64_t delay) {
    o_batch(ret, o, h >= 0 && h == h_quiet ? h_down : h, period, delay);
}
static void x_flush(void* ret, void* o, int32_t h) {
    if (h < 0 || h != h_quiet) {
        o_flush(ret, o, h);
        return;
    }
    extern pid_t gettid(void);
    pthread_mutex_lock(&lock);
    flushing = gettid();
    o_flush(ret, o, h_down);
    flushing = 0;
    pthread_mutex_unlock(&lock);  // the driver answers inside this call
}

// ---- events, order kept
static void send_as(void* o, const event_t* e, int32_t h, float v, bool wake) {
    event_t n = *e;
    n.sensor = h;
    n.type = T_TILT;
    n.u.f[0] = v;
    o_post(o, &n, 1, wake);
}
static void x_post2(void* o, const event_t* e, int32_t n, uint32_t wake) {
    extern pid_t gettid(void);
    int32_t from = 0;
    const int down = h_down, tilt = h_tilt, quiet = h_quiet;
    wake &= 0xff;
    if (quiet >= 0)
        for (int32_t i = 0; i < n; i++) {
            const event_t* s = &e[i];
            bool keep = true;
            if (s->type == 0 && s->sensor == down && flushing &&
                flushing == gettid()) {  // flush answer for our variant
                if (i > from) o_post(o, e + from, i - from, wake);
                event_t m = *s;
                m.sensor = m.u.meta.sensor = quiet;
                o_post(o, &m, 1, 0);
                from = i + 1;
                continue;
            }
            bool away = s->type == T_DOWN && s->sensor == down && s->u.f[0] > 0,
                 up = s->type == T_TILT && s->sensor == tilt && on_quiet;
            if (s->type == T_DOWN && s->sensor == down) keep = on_down;
            if (!away && !up && keep) continue;
            int32_t end = i + keep;
            if (end > from) o_post(o, e + from, end - from, wake);
            from = i + 1;
            if (away && on_tilt) send_as(o, s, tilt, 0, true);
            if (away && on_quiet) send_as(o, s, quiet, 0, false);
            if (up) send_as(o, s, quiet, s->u.f[0], false);
        }
    if (n > from || n <= 0) o_post(o, e + from, n - from, wake);
}
static void x_post(void* o, const event_t* e, int32_t n, uint32_t wake) {
    x_post2((char*)o + 4, e, n, wake);
}

// ---- start
#define SUB "_ZN7android8hardware7sensors4V2_16subhal14implementation13SensorsSubHal"
static bool same(void* lib, const char* sym, void* is) {
    void* s = dlsym(lib, sym);
    if (s && s == is) return true;
    LOG("driver differs: %s", sym);
    return false;
}
static void* put_on(void* lib, void** o) {
    void** vt = dlsym(lib,
                      "_ZTVN7android8hardware7sensors4V2_16subhal14implementation13SensorsSubHalE");
    void **p = o[0], **s = o[1];
    if (!vt || p != vt + HEAD || s != vt + 34) {
        LOG("driver differs: function table");
        return o;
    }
    if (!same(lib, SUB "8activateEib", p[P_ACT]) || !same(lib, SUB "5batchEixx", p[P_BATCH]) ||
        !same(lib, SUB "5flushEi", p[P_FLUSH]) ||
        !same(lib,
              SUB "18getSensorsList_2_1ENSt3__18functionIFvRKNS0_8hidl_vecINS2_10SensorInfoEEEEEE",
              p[P_LIST]) ||
        !same(lib, SUB "10postEventsEPK15sensors_event_tib", p[P_POST]) ||
        !same(lib,
              "_ZThn4_N7android8hardware7sensors4V2_"
              "16subhal14implementation13SensorsSubHal10postEventsEPK15sensors_event_tib",
              s[S_POST]))
        return o;
    memcpy(pt, p - HEAD, sizeof pt);
    memcpy(st, s - SHEAD, sizeof st);
    o_act = p[P_ACT];
    o_batch = p[P_BATCH];
    o_flush = p[P_FLUSH];
    o_list = p[P_LIST];
    o_post = s[S_POST];
    pt[HEAD + P_ACT] = x_act;
    pt[HEAD + P_BATCH] = x_batch;
    pt[HEAD + P_FLUSH] = x_flush;
    pt[HEAD + P_LIST] = x_list;
    pt[HEAD + P_POST] = x_post;
    st[SHEAD + S_POST] = x_post2;
    o[0] = pt + HEAD;
    o[1] = st + SHEAD;
    LOG("in place");
    return o;
}
static void* obj;
static uint32_t ver;
static pthread_once_t once = PTHREAD_ONCE_INIT;
static void start(void) {
    void* lib = dlopen(DRIVER, RTLD_NOW);
    if (!lib) {
        LOG("driver not loaded: %s", dlerror());
        return;
    }
    void* (*get)(uint32_t*) = dlsym(lib, "sensorsHalGetSubHal_2_1");
    if (!get) {
        LOG("driver has no entry");
        return;
    }
    obj = get(&ver);
    if (obj && ver == 0x2010000)
        obj = put_on(lib, obj);
    else
        LOG("driver version 0x%x, left alone", ver);
}
__attribute__((visibility("default"))) void* sensorsHalGetSubHal_2_1(uint32_t* version) {
    pthread_once(&once, start);
    *version = ver;
    return obj;
}
