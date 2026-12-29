// Copyright (C) 2026 Salih Efe Ergür
// SPDX-License-Identifier: GPL-3.0-only

/* compile CIL like Android init's secilc: -m -M true -G -N -c 30 */
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
typedef struct cil_db cil_db_t;
typedef struct sepol_policydb sepol_policydb_t;
typedef struct sepol_policy_file sepol_policy_file_t;
void cil_db_init(cil_db_t**);
int cil_add_file(cil_db_t*, const char*, const char*, size_t);
int cil_compile(cil_db_t*);
int cil_build_policydb(cil_db_t*, sepol_policydb_t**);
void cil_set_disable_neverallow(cil_db_t*, int);
void cil_set_attrs_expand_generated(cil_db_t*, int);
void cil_set_mls(cil_db_t*, int);
void cil_set_multiple_decls(cil_db_t*, int);
void cil_set_policy_version(cil_db_t*, int);
void cil_set_target_platform(cil_db_t*, int);
void cil_set_log_level(int);
int sepol_policy_file_create(sepol_policy_file_t**);
void sepol_policy_file_set_fp(sepol_policy_file_t*, FILE*);
int sepol_policydb_write(sepol_policydb_t*, sepol_policy_file_t*);
int main(int c, char** v) {
    cil_db_t* db;
    cil_db_init(&db);
    cil_set_log_level(2);
    cil_set_mls(db, 1);
    cil_set_multiple_decls(db, 1);
    cil_set_attrs_expand_generated(db, 1);
    cil_set_disable_neverallow(db, 1);
    cil_set_policy_version(db, 30);
    cil_set_target_platform(db, 0);
    for (int i = 2; i < c; i++) {
        FILE* f = fopen(v[i], "r");
        if (!f) {
            perror(v[i]);
            return 2;
        }
        fseek(f, 0, 2);
        long n = ftell(f);
        rewind(f);
        char* b = malloc(n + 1);
        if (fread(b, 1, n, f) != (size_t)n) return 2;
        fclose(f);
        if (cil_add_file(db, v[i], b, n)) {
            fprintf(stderr, "add failed %s\n", v[i]);
            return 1;
        }
    }
    if (cil_compile(db)) {
        fprintf(stderr, "COMPILE FAILED\n");
        return 1;
    }
    sepol_policydb_t* p;
    if (cil_build_policydb(db, &p)) {
        fprintf(stderr, "BUILD FAILED\n");
        return 1;
    }
    FILE* o = fopen(v[1], "w");
    sepol_policy_file_t* pf;
    sepol_policy_file_create(&pf);
    sepol_policy_file_set_fp(pf, o);
    int r = sepol_policydb_write(p, pf);
    fclose(o);
    printf("policy ok, write=%d\n", r);
    return r;
}
