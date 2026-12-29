// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

// Laptop stand-in for the sensor chip, the battery and the clock (r930night.c with -DSIM). Time
// runs SIM_SPEED times faster.
//   SIM_FILE = scenario, one per line: "<second> <word> <number>"; SIM_REC = recording for "play"
//   (its packets with their own times)
static char* hand;
static ll sim0, simWall;
static int simSpeed = 6000, simDead, simBat = 80, simCharge, simWorn = 1, simLight, simOn31,
           simListener, simLocked, simWarm;
static ll simFree = 7000000;
static __thread ll simPlay;
static __thread int simClock = -1;  // the clock this thread read last
static int simLate;                 // so many times: a pause before reading the other clock
static int simSet = -1, simResumes, simDev[4] = {0, 0, 1, 0};
static int device_(int* v) {
    if (getenv("SIM_NOSTATE")) return 0;
    memcpy(v, simDev, sizeof simDev);
    return 1;
}
static int once(void) {
    return 1;
}
static ll raw(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000000LL + t.tv_nsec / 1000;
}
static ll now(int c) {
    if (simClock >= 0 && c != simClock && simLate > 0) {
        simLate--;
        usleep(1000);
    }
    simClock = c;
    ll v = (raw() - sim0) * simSpeed / 1000;
    return c == CLOCK_REALTIME ? simPlay ? simPlay : simWall + v : v + 1000;
}
static void napms(ll ms) {
    usleep(ms * 1000 / simSpeed + 1);
}
static void nap(int s) {
    napms(s * 1000LL);
}
static void arm(int fd, ll ms) {
    ll ns = ms * 1000000 / simSpeed;
    struct itimerspec i = {{ns / 1000000000, ns % 1000000000}, {ns / 1000000000, ns % 1000000000}};
    timerfd_settime(fd, 0, &i, 0);
}
static int call(int code, int a, int b, const uint8_t* p, int n) {
    if (simDead) return -32;
    printf("  chip: %s %d%s\n",
           code == 1   ? "enable"
           : code == 2 ? "disable"
           : code == 3 ? n > 1 ? "config" : "flush"
           : code == 4 ? "message"
                       : "listener",
           code == 4 ? p[1] : b,
           code == 4 && p[0] == 180 ? p[2] == 30 ? " screen on" : " screen off" : "");
    if (code == 3 && b == 255)
        printf("  chip: profile %d %d %d %d %d\n", p[0], p[1], p[2], p[3], p[4]);
    if (code == 1 || code == 2) {
        if (b == 50) simWarm = code == 1;
        if (b == 36) simLight = code == 1;
        if (b == 31) simOn31 = code == 1;
    }
    if (code == 5) simListener = 1;
    return 0;
}
static int clockfd(void) {
    return simSet = eventfd(0, EFD_NONBLOCK);
}
static int clockevent(int f) {
    uint64_t x;
    return read(f, &x, 8) == 8;
}
static void watch_(void) {}
static void simclock(void) {
    uint64_t o = 1;
    if (simSet >= 0) (void)!write(simSet, &o, 8);
}
static void poke(void);
static int link_(void) {
    return simDead ? -1 : call(5, 0, 0, 0, 0);
}
static int alive(void) {
    return !simDead;
}
static int bat(void) {
    return simBat;
}
static int charging(void) {
    return simCharge;
}
static int worn(void) {
    return simWorn;
}
static int off_(void) {
    return getenv("SIM_OFF") != 0;
}
static void lock(int on) {
    simLocked = on;
}
static ll freekb(const char* d) {
    (void)d;
    return simFree;
}
static int give(const char* p) {
    return chmod(p, 0600);
}
static void pkt(int t, const uint8_t* d, int n) {
    if (!simListener || simDead) return;
    if (t == 36 && !simLight) return;
    if (t == 31 && !simOn31) return;
    if (t == 50 && !simWarm) return;
    data(1, t, d, n);
}
static void* script(void* u) {
    (void)u;
    FILE* f = fopen(getenv("SIM_FILE"), "r");
    char w[20];
    ll at;
    int v;
    while (fscanf(f, "%lld %19s %d", &at, w, &v) == 3) {
        ll d = at * 1000 - (now(CLOCK_BOOTTIME) - 1000);
        if (d > 0) napms(d);
        if (strcmp(w, "31") && strcmp(w, "36") && strcmp(w, "50")) printf("  >> %s %d\n", w, v);
        uint8_t b[3708] = {1, 1, 38};
        if (!strcmp(w, "sleep")) {
            b[11] = 1;
            b[12] = v;
            b[13] = v >> 8;
            pkt(30, b, 16);
        } else if (!strcmp(w, "wake")) {
            b[3] = v;
            b[11] = v;
            pkt(30, b, 16);
        }  // 1 = awake by force: status byte still 1
        else if (!strcmp(w, "31")) {
            b[2] = 39;
            b[5] = v;
            b[7] = 5;
            pkt(31, b, 3708);
        } else if (!strcmp(w, "50")) {
            b[0] = b[1] = 0;
            b[3] = 2;
            b[6] = v;
            for (int k = 0; k < v; k++) {
                float r = 30.5, s = 33.5 + k % 7 * .05f;
                memcpy(b + 7 + 9 * k, &r, 4);
                memcpy(b + 11 + 9 * k, &s, 4);
            }
            pkt(50, b, 7 + 9 * v);
        } else if (!strcmp(w, "36")) {
            b[4] = 1;
            b[10] = v;
            b[11] = v >> 8;
            pkt(36, b, 14 + 6 * v);
        } else if (!strcmp(w, "tick"))
            changed = 1;  // the next wake-up also does the regular checks
        else if (!strcmp(w, "reset")) {
            simLight = simOn31 = simWarm = 0;
            uint8_t z = 0;
            if (!simDead) data(2, 13, &z, 1);
        } else if (!strcmp(w, "dead")) {
            simDead = v;
            if (v) simListener = simLight = simOn31 = simWarm = 0;
        } else if (!strcmp(w, "screen")) {
            int l = v == 2;
            if (l != lit) {
                lit = l;
                poke();
            }
        } else if (!strcmp(w, "clock")) {
            simWall += v;
            simclock();
        } else if (!strcmp(w, "late")) {
            simLate = v;
        } else if (!strcmp(w, "resume")) {
            for (int k = 0; k < v; k++) {
                simResumes++;
                simclock();
                usleep(300);
            }
        } else if (!strcmp(w, "charge")) {
            simCharge = v;
            changed = 1;
            poke();
        } else if (!strcmp(w, "worn")) {
            simWorn = v;
            changed = 1;
            poke();
        } else if (!strcmp(w, "bed") || !strcmp(w, "saver") || !strcmp(w, "side")) {
            simDev[*w == 'b' ? 0 : w[1] == 'a' ? 1 : 3] = v;
            changed = 1;
            poke();
        } else if (!strcmp(w, "bat"))
            simBat = v;
        else if (!strcmp(w, "free"))
            simFree = v;
        else if (!strcmp(w, "body")) {
            char p[300];
            snprintf(p, 300, "%s/profile", hand);
            FILE* q = fopen(p, "w");
            fputc(v, q);
            fputc(70, q);
            fputc(33, q);
            fputc(1, q);
            fclose(q);
        } else if (!strcmp(w, "want")) {
            char p[300];
            snprintf(p, 300, "%s/want", hand);
            FILE* q = fopen(p, "w");
            fputc(v, q);
            fclose(q);
        } else if (!strcmp(w, "crash")) {
            fflush(stdout);
            _exit(9);
        } else if (!strcmp(w, "play")) {
            FILE* r = fopen(getenv("SIM_REC"), "rb");
            uint8_t h[12], *q = malloc(65536);
            ll first = 0, x;
            while (fread(h, 1, 12, r) == 12) {
                int l = h[2] | h[3] << 8;
                if (fread(q, 1, l, r) != (size_t)l) break;
                memcpy(&x, h + 4, 8);
                if (h[0] == 'E') continue;
                if (h[1] == 30) first = x;
                if (!first) continue;
                napms(h[1] == 30 ? 1 : 2000);
                simPlay = x;
                if (h[0] == 'D') pkt(h[1], q, l);
                simPlay = 0;
                if (h[1] == 30) napms(60000);
            }
            fclose(r);
            free(q);
        } else if (!strcmp(w, "end")) {
            int held = 1;
            for (int k = 0; k < 40 && held; k++) {
                usleep(1000);
                held = simLocked;
            }
            if (held) printf("  !! wake lock still held\n");
            kill(getpid(), SIGTERM);
            return 0;
        }
    }
    return 0;
}
static void* shim(void* dir) {  // takes hand-overs, as the real one does
    for (;;) {
        usleep(500);
        DIR* d = opendir(dir);
        struct dirent* e;
        if (!d) continue;
        while ((e = readdir(d))) {
            size_t l = strlen(e->d_name);
            if (l > 6 && !strcmp(e->d_name + l - 6, ".night")) {
                char a[400], b[400];
                snprintf(a, 400, "%s/%s", (char*)dir, e->d_name);
                snprintf(b, 400, "%.*s.sent", (int)strlen(a) - 6, a);
                rename(a, b);
            }
        }
        closedir(d);
    }
    return 0;
}
static int init_(void) {
    if (getenv("SIM_SPEED")) simSpeed = atoi(getenv("SIM_SPEED"));
    sim0 = raw();
    simWall = getenv("SIM_WALL") ? atoll(getenv("SIM_WALL")) : 1798400000000LL;
    // a screen event at second 0 is the state before the program starts, not a race with its start
    FILE* f = fopen(getenv("SIM_FILE"), "r");
    int v;
    if (f && fscanf(f, "0 screen %d", &v) == 1) lit = v == 2;
    if (f) fclose(f);
    pthread_t a, b;
    pthread_create(&a, 0, script, 0);
    if (getenv("SIM_SHIM")) pthread_create(&b, 0, shim, getenv("SIM_SHIM"));
    return 0;
}
