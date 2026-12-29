// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// stand-in for Android's properties: three of them, set by the test
#include <pthread.h>
#include <stdbool.h>
#include <time.h>
#define PROP_VALUE_MAX 92
typedef struct {
    const char* n;
    char v[92];
    uint32_t s;
    int set;
} prop_info;
extern prop_info P[3];
extern pthread_mutex_t pm;
extern pthread_cond_t pc;
extern uint32_t area;
static inline uint32_t __system_property_area_serial(void) {
    pthread_mutex_lock(&pm);
    uint32_t a = area;
    pthread_mutex_unlock(&pm);
    return a;
}
static inline const prop_info* __system_property_find(const char* n) {
    pthread_mutex_lock(&pm);
    prop_info* r = 0;
    for (int i = 0; i < 3; i++)
        if (!strcmp(P[i].n, n) && P[i].set) r = &P[i];
    pthread_mutex_unlock(&pm);
    return r;
}
static inline uint32_t __system_property_serial(const prop_info* p) {
    pthread_mutex_lock(&pm);
    uint32_t a = p->s;
    pthread_mutex_unlock(&pm);
    return a;
}
static inline void __system_property_read_callback(
        const prop_info* p, void (*f)(void*, const char*, const char*, uint32_t), void* c) {
    char v[92];
    pthread_mutex_lock(&pm);
    strcpy(v, p->v);
    uint32_t s = p->s;
    pthread_mutex_unlock(&pm);
    f(c, p->n, v, s);
}
// who waits for what: the test goes on when all threads have handled everything and wait again
static struct {
    const prop_info* p;
    uint32_t old;
    int in;
} W[3];
static int slots;
static __thread int slot = -1;
static bool quiet(void) {
    pthread_mutex_lock(&pm);
    bool q = true;
    for (int i = 0; i < 3; i++)
        if (!W[i].in || (W[i].p ? W[i].p->s : area) != W[i].old) q = false;
    pthread_mutex_unlock(&pm);
    return q;
}
static inline bool __system_property_wait(const prop_info* p, uint32_t old, uint32_t* n,
                                          const struct timespec* t) {
    (void)t;
    pthread_mutex_lock(&pm);
    if (slot < 0) slot = slots++;
    W[slot].p = p, W[slot].old = old, W[slot].in = 1;
    while ((p ? p->s : area) == old) pthread_cond_wait(&pc, &pm);
    W[slot].in = 0;
    *n = p ? p->s : area;
    pthread_mutex_unlock(&pm);
    return true;
}
