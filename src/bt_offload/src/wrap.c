// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

/* Loaded by Samsung's audio service as vendor.samsung.hardware.bluetooth.audio-impl.so.
 * Registers Samsung's provider (used by Samsung's audio driver), Pixel's generic provider, and in
 * front of the generic one a thin layer: A2DP offload sessions (type 2) go to Samsung's provider,
 * all others stay generic. Both interfaces have the same call numbers and parcel layouts for calls
 * 1-6 (provider) and 1-7 (port); evidence in HANDOFF.md section 36. */
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdlib.h>
#define L(p, ...) __android_log_print(p, "r930bt", __VA_ARGS__)
#define I(...) L(ANDROID_LOG_INFO, __VA_ARGS__)
#define E(...) L(ANDROID_LOG_ERROR, __VA_ARGS__)
#define STD "android.hardware.bluetooth.audio.IBluetoothAudio"
#define SEH "vendor.samsung.hardware.bluetooth.audio.ISehBluetoothAudio"
#define VENDOR_FLAG 0x10000000u /* FLAG_PRIVATE_VENDOR, as both vendor libraries pass it */
#define OFFLOAD 2 /* A2DP_HARDWARE_OFFLOAD_ENCODING_DATAPATH, same number on both sides */
enum { VERSION = 0xffffff, HASH = 0xfffffe };

extern int createIBluetoothAudioProviderFactory(void);
static AIBinder* (*check_service)(const char*);
static binder_exception_t (*add_service)(AIBinder*, const char*);
static void (*mark_vintf)(AIBinder*);
static AIBinder_Class *c_factory, *c_provider, *c_port, *c_hostport;
static AIBinder *generic, *samsung;
static AIBinder_DeathRecipient* deaths; /* one for all sessions, never deleted */

typedef struct {
    AIBinder* host;
    pthread_mutex_t m;
    AParcel* cfg;
} Port; /* Samsung's driver -> Bluetooth stack */
typedef struct {
    AIBinder* seh;
    pthread_mutex_t m;
    AIBinder* port;
    AIBinder* host;
    struct Link* link;
    int active;
    int refs;
} Prov;
/* What a death notice points to. Holds a reference on its provider until libbinder says the notice
 * can no longer come. */
typedef struct Link {
    Prov* p;
    AIBinder* host;
} Link;

/* Sends the unread rest of `in` (or, with `first`, that binder and then the rest) and copies the
 * whole answer to `out`. */
static binder_status_t forward(AIBinder* to, transaction_code_t code, const AParcel* in,
                               AParcel* out, AIBinder* first) {
    AParcel *p = 0, *r = 0;
    binder_status_t s = AIBinder_prepareTransaction(to, &p);
    if (s) return s;
    int32_t pos = AParcel_getDataPosition(in), n = AParcel_getDataSize(in) - pos;
    if (first) s = AParcel_writeStrongBinder(p, first);
    if (!s && n > 0) s = AParcel_appendFrom(in, p, pos, n);
    if (s) {
        AParcel_delete(p);
        return s;
    }
    s = AIBinder_transact(to, code, &p, &r, VENDOR_FLAG);
    if (!s && out && r && AParcel_getDataSize(r) > 0)
        s = AParcel_appendFrom(r, out, 0, AParcel_getDataSize(r));
    if (r) AParcel_delete(r);
    return s;
}
static binder_status_t ok_header(AParcel* out) {
    AStatus* a = AStatus_newOk();
    binder_status_t s = AParcel_writeStatusHeader(out, a);
    AStatus_delete(a);
    return s;
}
static binder_status_t meta(transaction_code_t code, AParcel* out, int v) {
    binder_status_t s = ok_header(out);
    if (s) return s;
    return code == VERSION ? AParcel_writeInt32(out, v) : AParcel_writeString(out, "notfrozen", 9);
}

/* Keeps a copy of the AudioConfiguration at the read position (position is restored). */
static AParcel* copy_cfg(const AParcel* in) {
    int32_t pos = AParcel_getDataPosition(in), there = 0, tag = 0, there2 = 0, size = 0, codec = 0,
            at;
    AParcel* c = 0;
    if (!AParcel_readInt32(in, &there) && there && !AParcel_readInt32(in, &tag) && tag == 1 &&
        !AParcel_readInt32(in, &there2) && there2) {
        at = AParcel_getDataPosition(in);
        if (!AParcel_readInt32(in, &size) && size >= 8 && size <= AParcel_getDataSize(in) - at &&
            !AParcel_readInt32(in, &codec)) {
            c = AParcel_create();
            if (AParcel_appendFrom(in, c, pos, at + size - pos)) {
                AParcel_delete(c);
                c = 0;
            }
        }
    }
    AParcel_setDataPosition(in, pos);
    I("configuration: kind %d codec %d (1 SBC, 2 AAC), %s", tag, codec, c ? "kept" : "NOT kept");
    return c;
}

/* ---- port ---- */
static void* same(void* a) {
    return a;
}
static void port_free(void* u) {
    Port* p = u;
    if (p->cfg) AParcel_delete(p->cfg);
    AIBinder_decStrong(p->host);
    pthread_mutex_destroy(&p->m);
    free(p);
}
static binder_status_t port_tx(AIBinder* b, transaction_code_t code, const AParcel* in,
                               AParcel* out) {
    Port* p = AIBinder_getUserData(b);
    binder_status_t s;
    if (code == VERSION || code == HASH) return meta(code, out, 1);
    if (code >= 1 && code <= 7) {
        s = forward(p->host, code, in, out, 0);
        if (code != 1 || s) I("driver -> stack call %u: %d", code, s);
        return s;
    }
    if (code == 8) { /* sehGetAudioConfiguration, only Samsung has it */
        pthread_mutex_lock(&p->m);
        s = STATUS_INVALID_OPERATION;
        if (p->cfg && !(s = ok_header(out)))
            s = AParcel_appendFrom(p->cfg, out, 0, AParcel_getDataSize(p->cfg));
        pthread_mutex_unlock(&p->m);
        I("driver asked for the configuration: %d", s);
        return s;
    }
    return STATUS_UNKNOWN_TRANSACTION;
}
static binder_status_t none_tx(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    (void)b;
    (void)c;
    (void)i;
    (void)o;
    return STATUS_UNKNOWN_TRANSACTION;
}
static void no_free(void* u) {
    (void)u;
}

/* ---- provider ---- */
static void put(Prov* p) {
    if (__atomic_sub_fetch(&p->refs, 1, __ATOMIC_ACQ_REL)) return;
    AIBinder_decStrong(p->seh);
    pthread_mutex_destroy(&p->m);
    free(p);
}
/* Takes the current port and host out of the provider; the caller releases them. */
static void release(Prov* p) {
    pthread_mutex_lock(&p->m);
    AIBinder *port = p->port, *host = p->host;
    Link* l = p->link;
    p->port = p->host = 0;
    p->link = 0;
    pthread_mutex_unlock(&p->m);
    if (host) {
        if (l) AIBinder_unlinkToDeath(host, deaths, l);
        AIBinder_decStrong(host);
    }
    if (port) AIBinder_decStrong(port);
}
/* Ends Samsung's session once; with `host` only if it is still the session of that host. */
static void end_seh(Prov* p, AIBinder* host) {
    pthread_mutex_lock(&p->m);
    int go = p->active && (!host || host == p->host);
    if (go) p->active = 0;
    pthread_mutex_unlock(&p->m);
    if (!go) return;
    AParcel *a = 0, *r = 0;
    if (!AIBinder_prepareTransaction(p->seh, &a)) AIBinder_transact(p->seh, 1, &a, &r, VENDOR_FLAG);
    if (r) AParcel_delete(r);
    I("offload session ended for the stack");
}
static void host_died(void* u) {
    Link* l = u;
    I("Bluetooth stack died");
    end_seh(l->p, l->host);
}
static void host_unlinked(void* u) {
    Link* l = u;
    put(l->p);
    free(l);
} /* after any running host_died; may run under libbinder's lock */
static void prov_free(void* u) {
    Prov* p = u;
    end_seh(p, 0);
    release(p);
    put(p);
}
static binder_status_t start(Prov* p, const AParcel* in, AParcel* out) {
    AIBinder* host = 0;
    binder_status_t s = AParcel_readStrongBinder(in, &host);
    if (s) return s;
    if (!host) return STATUS_UNEXPECTED_NULL;
    if (!AIBinder_associateClass(host, c_hostport)) {
        E("unexpected port class");
        AIBinder_decStrong(host);
        return STATUS_BAD_TYPE;
    }
    release(p);
    Port* q = calloc(1, sizeof *q);
    if (!q) {
        AIBinder_decStrong(host);
        return STATUS_NO_MEMORY;
    }
    pthread_mutex_init(&q->m, 0);
    q->host = host;
    q->cfg = copy_cfg(in);
    AIBinder* port = AIBinder_new(c_port, q);
    mark_vintf(port);
    s = forward(p->seh, 2, in, out, port);
    AIBinder_incStrong(host);
    Link* l = malloc(sizeof *l);
    binder_status_t d = STATUS_NO_MEMORY;
    pthread_mutex_lock(&p->m);
    p->port = port;
    p->host = host;
    p->active = !s;
    if (l) {
        l->p = p;
        l->host = host;
        __atomic_add_fetch(&p->refs, 1, __ATOMIC_RELAXED);
        d = AIBinder_linkToDeath(host, deaths, l);
        if (!d) p->link = l;
    } /* on failure host_unlinked has run already */
    pthread_mutex_unlock(&p->m);
    if (d) {
        E("no death notice for the stack: %d", d);
        if (d == STATUS_DEAD_OBJECT) end_seh(p, host);
    }
    I("offload session start: %d", s);
    return s;
}
static binder_status_t prov_tx(AIBinder* b, transaction_code_t code, const AParcel* in,
                               AParcel* out) {
    Prov* p = AIBinder_getUserData(b);
    binder_status_t s;
    if (code == VERSION || code == HASH) return meta(code, out, 3);
    if (code == 2) return start(p, in, out);
    if (code == 5) {
        AParcel* c = copy_cfg(in);
        pthread_mutex_lock(&p->m);
        AIBinder* port = p->port;
        if (port) AIBinder_incStrong(port);
        pthread_mutex_unlock(&p->m);
        if (port && c) {
            Port* q = AIBinder_getUserData(port);
            pthread_mutex_lock(&q->m);
            AParcel* o = q->cfg;
            q->cfg = c;
            c = o;
            pthread_mutex_unlock(&q->m);
        }
        if (c) AParcel_delete(c);
        if (port) AIBinder_decStrong(port);
    }
    if (code == 1) {
        pthread_mutex_lock(&p->m);
        p->active = 0;
        pthread_mutex_unlock(&p->m);
    }
    if (code >= 1 && code <= 6) {
        s = forward(p->seh, code, in, out, 0);
        I("stack -> driver call %u: %d", code, s);
        if (code == 1) release(p);
        return s;
    }
    return STATUS_UNKNOWN_TRANSACTION;
}

/* ---- factory ---- */
static binder_status_t open_offload(AParcel* out) {
    AParcel *a = 0, *r = 0;
    AStatus* st = 0;
    AIBinder* seh = 0;
    binder_status_t s = AIBinder_prepareTransaction(samsung, &a);
    if (s) return s;
    s = AParcel_writeByte(a, OFFLOAD);
    if (s) {
        AParcel_delete(a);
        return s;
    }
    s = AIBinder_transact(samsung, 2, &a, &r, VENDOR_FLAG);
    if (!s) s = AParcel_readStatusHeader(r, &st);
    if (!s && AStatus_isOk(st)) s = AParcel_readStrongBinder(r, &seh);
    if (st) AStatus_delete(st);
    if (r) AParcel_delete(r);
    if (s || !seh || !AIBinder_getClass(seh)) {
        E("Samsung's offload provider not available: %d", s);
        if (seh) AIBinder_decStrong(seh);
        return s ? s : STATUS_UNEXPECTED_NULL;
    }
    Prov* p = calloc(1, sizeof *p);
    if (!p) {
        AIBinder_decStrong(seh);
        return STATUS_NO_MEMORY;
    }
    p->seh = seh;
    p->refs = 1;
    pthread_mutex_init(&p->m, 0);
    AIBinder* b = AIBinder_new(c_provider, p);
    mark_vintf(b);
    s = ok_header(out);
    if (!s) s = AParcel_writeStrongBinder(out, b);
    AIBinder_decStrong(b);
    I("offload provider opened: %d", s);
    return s;
}
static binder_status_t fact_tx(AIBinder* b, transaction_code_t code, const AParcel* in,
                               AParcel* out) {
    (void)b;
    int32_t pos = AParcel_getDataPosition(in);
    int8_t type = 0;
    if (code >= 1 && code <= 3) {
        binder_status_t s = AParcel_readByte(in, &type);
        if (s) return s;
        AParcel_setDataPosition(in, pos);
    }
    if (type == OFFLOAD && code == 2) return open_offload(out);
    if (type == OFFLOAD &&
        code == 3) { /* no ProviderInfo: keeps the stack on the first version of the chip command */
        binder_status_t s = ok_header(out);
        return s ? s : AParcel_writeInt32(out, 0);
    }
    return forward(generic, code, in, out, 0);
}

static int setup(void) {
    void* h = dlopen("libbinder_ndk.so", RTLD_NOW);
    if (!h) {
        E("no libbinder_ndk");
        return -1;
    }
    check_service = (void*)dlsym(h, "AServiceManager_checkService");
    add_service = (void*)dlsym(h, "AServiceManager_addService");
    mark_vintf = (void*)dlsym(h, "AIBinder_markVintfStability");
    if (!check_service || !add_service || !mark_vintf) {
        E("binder functions missing");
        return -1;
    }
    generic = check_service(STD "ProviderFactory/default");
    samsung = check_service(SEH "ProviderFactory/default");
    if (!generic || !samsung || !AIBinder_getClass(generic) || !AIBinder_getClass(samsung)) {
        E("providers not found here: %p %p", (void*)generic, (void*)samsung);
        return -1;
    }
    c_factory = AIBinder_Class_define(STD "ProviderFactory", same, no_free, fact_tx);
    c_provider = AIBinder_Class_define(STD "Provider", same, prov_free, prov_tx);
    c_hostport = AIBinder_Class_define(STD "Port", same, no_free, none_tx);
    c_port = AIBinder_Class_define(SEH "Port", same, port_free, port_tx);
    if (!c_factory || !c_provider || !c_hostport || !c_port) return -1;
    deaths = AIBinder_DeathRecipient_new(host_died);
    if (!deaths) return -1;
    AIBinder_DeathRecipient_setOnUnlinked(deaths, host_unlinked);
    AIBinder* f = AIBinder_new(c_factory, 0);
    mark_vintf(f);
    int s = add_service(f, STD "ProviderFactory/default");
    I("offload layer registered: %d", s);
    return s;
}

__attribute__((visibility("default"))) int createISehBluetoothAudioProviderFactory(void) {
    int s = -1, r;
    void* h = dlopen("/vendor/lib/vendor.samsung.hardware.bluetooth.audio-impl.so", RTLD_NOW);
    int (*f)(void) = h ? (int (*)(void))dlsym(h, "createISehBluetoothAudioProviderFactory") : 0;
    if (f && f != createISehBluetoothAudioProviderFactory) s = f();
    r = createIBluetoothAudioProviderFactory();
    I("samsung provider: %d, standard provider: %d", s, r);
    if (!s && !r) setup(); /* if this fails the generic provider stays: software encoding only */
    return s ? r : s;
}
