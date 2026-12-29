// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

/* Laptop test of src/wrap.c against a small imitation of libbinder_ndk. Checks forwarding, saved
 * configuration, death, reference counts. */
#include <assert.h>
#define __assert __assert_ndk
#define dlopen m_dlopen
#define dlsym m_dlsym
#include "../src/wrap.c"
#undef __assert
#undef dlopen
#undef dlsym
#include <assert.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
struct AParcel {
    uint8_t d[4096];
    int n, pos;
    AIBinder* b[8];
    int bp[8], nb;
};
struct AIBinder_Class {
    const char* desc;
    AIBinder_Class_onCreate c;
    AIBinder_Class_onDestroy f;
    AIBinder_Class_onTransact t;
};
struct AIBinder {
    int ref;
    AIBinder_Class* c;
    void* u;
    int remote, vintf;
    const char* rdesc;
    AIBinder_DeathRecipient* dr;
    void* ck;
};
struct AIBinder_DeathRecipient {
    AIBinder_DeathRecipient_onBinderDied f;
    AIBinder_DeathRecipient_onBinderUnlinked u;
};
struct AStatus {
    int x;
};
static int live_b, live_p;
static AIBinder* reg[2];
int __android_log_print(int p, const char* t, const char* f, ...) {
    va_list a;
    va_start(a, f);
    printf("   [%d %s] ", p, t);
    vprintf(f, a);
    puts("");
    va_end(a);
    return 0;
}
AParcel* AParcel_create(void) {
    live_p++;
    return calloc(1, sizeof(AParcel));
}
void AParcel_delete(AParcel* p) {
    if (!p) return;
    for (int i = 0; i < p->nb; i++) AIBinder_decStrong(p->b[i]);
    live_p--;
    free(p);
}
int32_t AParcel_getDataPosition(const AParcel* p) {
    return p->pos;
}
int32_t AParcel_getDataSize(const AParcel* p) {
    return p->n;
}
binder_status_t AParcel_setDataPosition(const AParcel* p, int32_t x) {
    ((AParcel*)p)->pos = x;
    return 0;
}
binder_status_t AParcel_writeInt32(AParcel* p, int32_t v) {
    memcpy(p->d + p->n, &v, 4);
    p->n += 4;
    p->pos = p->n;
    return 0;
}
binder_status_t AParcel_readInt32(const AParcel* q, int32_t* v) {
    AParcel* p = (AParcel*)q;
    if (p->pos + 4 > p->n) return STATUS_NOT_ENOUGH_DATA;
    memcpy(v, p->d + p->pos, 4);
    p->pos += 4;
    return 0;
}
binder_status_t AParcel_writeByte(AParcel* p, int8_t v) {
    return AParcel_writeInt32(p, v);
}
binder_status_t AParcel_readByte(const AParcel* p, int8_t* v) {
    int32_t x;
    binder_status_t s = AParcel_readInt32(p, &x);
    if (!s) *v = x;
    return s;
}
binder_status_t AParcel_writeString(AParcel* p, const char* s, int32_t n) {
    (void)s;
    return AParcel_writeInt32(p, n);
}
binder_status_t AParcel_writeStrongBinder(AParcel* p, AIBinder* b) {
    AIBinder_incStrong(b);
    p->b[p->nb] = b;
    p->bp[p->nb++] = p->n;
    return AParcel_writeInt32(p, 0xb1b);
}
binder_status_t AParcel_readStrongBinder(const AParcel* q, AIBinder** b) {
    for (int i = 0; i < q->nb; i++)
        if (q->bp[i] == q->pos) {
            *b = q->b[i];
            AIBinder_incStrong(*b);
            ((AParcel*)q)->pos += 4;
            return 0;
        }
    return STATUS_BAD_TYPE;
}
binder_status_t AParcel_appendFrom(const AParcel* f, AParcel* t, int32_t a, int32_t n) {
    assert(a >= 0 && n >= 0 && a + n <= f->n);
    for (int i = 0; i < f->nb; i++)
        if (f->bp[i] >= a && f->bp[i] < a + n) {
            AIBinder_incStrong(f->b[i]);
            t->b[t->nb] = f->b[i];
            t->bp[t->nb++] = t->n + f->bp[i] - a;
        }
    memcpy(t->d + t->n, f->d + a, n);
    t->n += n;
    t->pos = t->n;
    return 0;
}
AStatus* AStatus_newOk(void) {
    return calloc(1, 4);
}
void AStatus_delete(AStatus* s) {
    free(s);
}
bool AStatus_isOk(const AStatus* s) {
    return !s->x;
}
binder_status_t AParcel_writeStatusHeader(AParcel* p, const AStatus* s) {
    return AParcel_writeInt32(p, s->x);
}
binder_status_t AParcel_readStatusHeader(const AParcel* p, AStatus** s) {
    *s = AStatus_newOk();
    return AParcel_readInt32(p, &(*s)->x);
}
AIBinder_Class* AIBinder_Class_define(const char* d, AIBinder_Class_onCreate c,
                                      AIBinder_Class_onDestroy f, AIBinder_Class_onTransact t) {
    static AIBinder_Class k[16];
    static int n;
    k[n] = (AIBinder_Class){d, c, f, t};
    return &k[n++];
}
AIBinder* AIBinder_new(const AIBinder_Class* c, void* a) {
    AIBinder* b = calloc(1, sizeof *b);
    b->ref = 1;
    b->c = (void*)c;
    b->u = c->c(a);
    live_b++;
    return b;
}
void AIBinder_incStrong(AIBinder* b) {
    if (b) b->ref++;
}
void AIBinder_decStrong(AIBinder* b) {
    assert(b->ref > 0);
    if (!--b->ref) {
        if (b->c) b->c->f(b->u);
        live_b--;
        free(b);
    }
}
void* AIBinder_getUserData(AIBinder* b) {
    return b->u;
}
const AIBinder_Class* AIBinder_getClass(AIBinder* b) {
    return b->c;
}
bool AIBinder_associateClass(AIBinder* b, const AIBinder_Class* c) {
    if (b->remote && !strcmp(b->rdesc, c->desc)) {
        b->u = b->u;
        return true;
    }
    return b->c == c;
}
binder_status_t AIBinder_prepareTransaction(AIBinder* b, AParcel** p) {
    assert(b->c || b->remote);
    *p = AParcel_create();
    AParcel_writeInt32(*p, 0x70ce);
    return 0;
}
binder_status_t AIBinder_transact(AIBinder* b, transaction_code_t c, AParcel** p, AParcel** r,
                                  binder_flags_t f) {
    assert(f == VENDOR_FLAG);
    *r = AParcel_create();
    (*p)->pos = 4;
    binder_status_t s = b->c->t(b, c, *p, *r);
    (*r)->pos = 0;
    AParcel_delete(*p);
    *p = 0;
    if (s) {
        AParcel_delete(*r);
        *r = 0;
    }
    return s;
}
AIBinder_DeathRecipient* AIBinder_DeathRecipient_new(AIBinder_DeathRecipient_onBinderDied f) {
    AIBinder_DeathRecipient* d = malloc(sizeof *d);
    d->f = f;
    d->u = 0;
    return d;
}
void AIBinder_DeathRecipient_setOnUnlinked(AIBinder_DeathRecipient* d,
                                           AIBinder_DeathRecipient_onBinderUnlinked u) {
    d->u = u;
}
void AIBinder_DeathRecipient_delete(AIBinder_DeathRecipient* d) {
    free(d);
}
/* As libbinder_ndk: the unlinked callback comes once per link, also when linking fails, and only
 * after a running notice. */
static int notice, dead, links;
binder_status_t AIBinder_linkToDeath(AIBinder* b, AIBinder_DeathRecipient* d, void* c) {
    if (dead) {
        if (d->u) d->u(c);
        return STATUS_DEAD_OBJECT;
    }
    b->dr = d;
    b->ck = c;
    links++;
    return 0;
}
binder_status_t AIBinder_unlinkToDeath(AIBinder* b, AIBinder_DeathRecipient* d, void* c) {
    if (!b->dr) return STATUS_NAME_NOT_FOUND;
    assert(b->dr == d && b->ck == c);
    if (notice) return 0;
    b->dr = 0;
    links--;
    if (d->u) d->u(c);
    return 0;
}
static void die(AIBinder* b) {
    AIBinder_DeathRecipient* d = b->dr;
    void* c = b->ck;
    d->f(c);
    b->dr = 0;
    links--;
    if (d->u) d->u(c);
}
/* fakes */
static AIBinder* held;
static int ended, hostcalls[9], gen_calls[4], provcalls[7], lastarg;
static binder_status_t gen_t(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    (void)b;
    (void)i;
    gen_calls[c & 3]++;
    AParcel_writeInt32(o, 0);
    return AParcel_writeInt32(o, 777);
}
static binder_status_t host_t(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    (void)b;
    hostcalls[c]++;
    AParcel_readInt32(i, &lastarg);
    return AParcel_writeInt32(o, 0);
}
static int cfgseen[16], ncfg;
static binder_status_t sp_t(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    (void)b;
    provcalls[c]++;
    if (c == 1) {
        ended++;
        if (held) AIBinder_decStrong(held);
        held = 0;
    }
    if (c == 2) {
        if (held) AIBinder_decStrong(held);
        held = 0;
        assert(!AParcel_readStrongBinder(i, &held));
        ncfg = 0;
        while (ncfg < 16 && !AParcel_readInt32(i, &cfgseen[ncfg])) ncfg++;
        AParcel_writeInt32(o, 0);
        return AParcel_writeInt32(o, 4242);
    }
    if (c == 3 || c == 4) AParcel_readInt32(i, &lastarg);
    return AParcel_writeInt32(o, 0);
}
static AIBinder_Class spc = {SEH "Provider", same, no_free, sp_t}, sfc,
                      gc = {STD "ProviderFactory", same, no_free, gen_t},
                      hc = {STD "Port", same, no_free, host_t};
static binder_status_t sf_t(AIBinder* b, transaction_code_t c, const AParcel* i, AParcel* o) {
    (void)b;
    int8_t t = 0;
    AParcel_readByte(i, &t);
    assert(c == 2 && t == 2);
    AParcel_writeInt32(o, 0);
    AIBinder* p = AIBinder_new(&spc, 0);
    AParcel_writeStrongBinder(o, p);
    AIBinder_decStrong(p);
    return 0;
}
static AIBinder* m_check(const char* n) {
    AIBinder* b = strstr(n, "ISeh") ? reg[1] : reg[0];
    AIBinder_incStrong(b);
    return b;
}
static binder_exception_t m_add(AIBinder* b, const char* n) {
    assert(!strcmp(n, STD "ProviderFactory/default"));
    AIBinder_incStrong(b);
    AIBinder_decStrong(reg[0]);
    reg[0] = b;
    return 0;
}
static void m_mark(AIBinder* b) {
    b->vintf = 1;
}
static int m_seh(void) {
    sfc = (AIBinder_Class){SEH "ProviderFactory", same, no_free, sf_t};
    reg[1] = AIBinder_new(&sfc, 0);
    return 0;
}
int createIBluetoothAudioProviderFactory(void) {
    reg[0] = AIBinder_new(&gc, 0);
    return 0;
}
void* m_dlopen(const char* n, int f) {
    (void)n;
    (void)f;
    return (void*)1;
}
void* m_dlsym(void* h, const char* n) {
    (void)h;
    return strstr(n, "check")  ? (void*)m_check
           : strstr(n, "addS") ? (void*)m_add
           : strstr(n, "mark") ? (void*)m_mark
                               : (void*)m_seh;
}
static AParcel* call(AIBinder* b, int c, AParcel* p) {
    AParcel* r = 0;
    assert(!AIBinder_transact(b, c, &p, &r, VENDOR_FLAG));
    return r;
}
static AParcel* req(AIBinder* b) {
    AParcel* p;
    AIBinder_prepareTransaction(b, &p);
    return p;
}
static void aac(AParcel* p, int rate) {
    int v[] = {1, 1, 1, /*size*/ 40, 2, rate, 1005, 0, 1, 1, 4, 5, 6};
    for (unsigned i = 0; i < 13; i++) AParcel_writeInt32(p, v[i]);
}
static int rd(AParcel* r) {
    int v = -1;
    AParcel_readInt32(r, &v);
    return v;
}
int main(void) {
    assert(!createISehBluetoothAudioProviderFactory());
    AIBinder* f = reg[0];
    assert(f->c == c_factory && f->vintf);
    AParcel *p = req(f), *r;
    AParcel_writeByte(p, 1);
    r = call(f, 2, p);
    assert(rd(r) == 0 && rd(r) == 777 && gen_calls[2] == 1);
    AParcel_delete(r);
    puts("software session -> generic: ok");
    p = req(f);
    AParcel_writeByte(p, 2);
    r = call(f, 1, p);
    assert(gen_calls[1] == 1);
    AParcel_delete(r);
    p = req(f);
    AParcel_writeByte(p, 2);
    r = call(f, 3, p);
    assert(rd(r) == 0 && rd(r) == 0 && !gen_calls[3]);
    AParcel_delete(r);
    puts("capabilities generic, provider info empty: ok");
    int b0 = live_b, p0 = live_p;
    AIBinder* prov = 0;
    p = req(f);
    AParcel_writeByte(p, 2);
    r = call(f, 2, p);
    assert(rd(r) == 0 && !AParcel_readStrongBinder(r, &prov));
    AParcel_delete(r);
    assert(prov->vintf);
    for (int round = 0; round < 3; round++) {
        AIBinder* h = AIBinder_new(&hc, 0);
        h->remote = 1;
        h->rdesc = STD "Port";
        p = req(prov);
        AParcel_writeStrongBinder(p, h);
        aac(p, 256000);
        AParcel_writeInt32(p, 1);
        AParcel_writeInt32(p, 2);
        r = call(prov, 2, p);
        assert(rd(r) == 0 && rd(r) == 4242);
        AParcel_delete(r);
        assert(ncfg == 15 && cfgseen[0] == 1 && cfgseen[4] == 2 && cfgseen[5] == 256000 &&
               cfgseen[14] == 2 && held && held->c == c_port);
        p = req(held);
        AParcel_writeInt32(p, 1);
        int before = hostcalls[2];
        r = call(held, 2, p);
        assert(hostcalls[2] == before + 1 && lastarg == 1 && rd(r) == 0);
        AParcel_delete(r);
        p = req(prov);
        AParcel_writeInt32(p, 1);
        r = call(prov, 3, p);
        assert(lastarg == 1);
        AParcel_delete(r);
        r = call(held, 8, req(held));
        assert(rd(r) == 0);
        for (int i = 0; i < 13; i++) assert(rd(r) == cfgseen[i]);
        assert(rd(r) == -1);
        AParcel_delete(r);
        p = req(prov);
        aac(p, 128000);
        r = call(prov, 5, p);
        AParcel_delete(r);
        r = call(held, 8, req(held));
        for (int i = 0; i < 6; i++) rd(r);
        assert(rd(r) == 128000);
        AParcel_delete(r);
        if (round == 1) {
            int e = ended;
            die(h);
            assert(ended == e + 1);
            puts("stack death ends the session: ok");
        } else if (round == 0) {
            r = call(prov, 1, req(prov));
            AParcel_delete(r);
            assert(!held);
            puts("start, stream, configuration, update, end: ok");
        }
        AIBinder_decStrong(h);
    } /* round 2 ends by dropping the provider while a session runs */
    AIBinder* h = 0;
    int e = ended;
    AIBinder_decStrong(prov);
    assert(ended == e + 1 && !links);
    puts("provider dropped during a session ends it: ok");
    for (int k = 0; k < 3;
         k++) { /* 0: notice under way while the provider is freed, 1: stack already dead at the
                   start, 2: notice of an old port after a new start */
        p = req(f);
        AParcel_writeByte(p, 2);
        r = call(f, 2, p);
        rd(r);
        assert(!AParcel_readStrongBinder(r, &prov));
        AParcel_delete(r);
        h = AIBinder_new(&hc, 0);
        h->remote = 1;
        h->rdesc = STD "Port";
        e = ended;
        dead = k == 1;
        p = req(prov);
        AParcel_writeStrongBinder(p, h);
        aac(p, 256000);
        r = call(prov, 2, p);
        AParcel_delete(r);
        dead = 0;
        if (k == 1) {
            assert(ended == e + 1);
            AIBinder_decStrong(prov);
            assert(ended == e + 1);
            puts("stack dead at the start: ok");
        }
        if (k == 0) {
            notice = 1;
            AIBinder_decStrong(prov);
            notice = 0;
            die(h);
            assert(ended == e + 1);
            puts("notice while the provider is freed: ok");
        }
        if (k == 2) {
            AIBinder* h2 = AIBinder_new(&hc, 0);
            h2->remote = 1;
            h2->rdesc = STD "Port";
            notice = 1;
            p = req(prov);
            AParcel_writeStrongBinder(p, h2);
            aac(p, 256000);
            r = call(prov, 2, p);
            AParcel_delete(r);
            notice = 0;
            e = ended;
            die(h);
            assert(ended == e);
            puts("late notice of an old port: ok");
            AIBinder_decStrong(prov);
            assert(ended == e + 1);
            AIBinder_decStrong(h2);
        }
        AIBinder_decStrong(h);
        assert(!links);
    }
    if (held) {
        AIBinder_decStrong(held);
        held = 0;
    }
    assert(live_b == b0 && live_p == p0);
    puts("nothing leaked: ok");
    puts("ALL PASS");
}
