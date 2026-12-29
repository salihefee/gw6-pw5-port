// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Laptop stand-in: a chip whose light costs are known; writes every command to sim/calls
static int H = 1, O, k;
static void gauge(void);
static int connect_(void) {
    return 0;
}
static int call(int code, int a, int b, const uint8_t* p, int n) {
    FILE* f = fopen("sim/calls", "a");
    fprintf(f, "%d %d %d", code, a, b);
    for (int i = 0; i < n; i++) fprintf(f, " %02x", p[i]);
    fputc('\n', f);
    fclose(f);
    char* e = getenv("FAIL");
    if (e && ++k == atoi(e)) return -32;
    if (code == 4)
        H = p[0] == 0x37;
    else
        O = code == 1;
    gauge();
    return 0;
}
static void gauge(void) {
    static int z;
    z = (z * 1103515245 + 12345) & 0x7fffffff;
    int i = -(25000 + H * 6000 + O * 9000 + (z >> 8) % 16000 - 8000);
    FILE* f = fopen(BAT "batt_current_ua_now", "w");
    fprintf(f, "%d\n", i);
    fclose(f);
}
static int screen(void) {
    static int c;
    if (++c % 8 == 0) gauge();
    return c > 300 && c < 320 ? 2 : 4;
}
