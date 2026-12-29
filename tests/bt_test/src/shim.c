// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

/* libc++'s std::__1::__hash_memory(void const*, unsigned) (32-bit murmur2), missing in Samsung's
 * vendor libc++ */
typedef unsigned u32;
typedef unsigned char u8;
__attribute__((visibility("default"))) u32
hash_memory(const void* k, u32 len) __asm__("_ZNSt3__113__hash_memoryEPKvj");
static u32 ld(const u8* p) {
    return p[0] | p[1] << 8 | p[2] << 16 | (u32)p[3] << 24;
}
u32 hash_memory(const void* k, u32 len) {
    const u32 m = 0x5bd1e995;
    u32 h = len;
    const u8* d = k;
    for (; len >= 4; d += 4, len -= 4) {
        u32 x = ld(d);
        x *= m;
        x ^= x >> 24;
        x *= m;
        h *= m;
        h ^= x;
    }
    switch (len) {
        case 3:
            h ^= d[2] << 16; /*fall*/
        case 2:
            h ^= d[1] << 8; /*fall*/
        case 1:
            h ^= d[0];
            h *= m;
    }
    h ^= h >> 13;
    h *= m;
    h ^= h >> 15;
    return h;
}
