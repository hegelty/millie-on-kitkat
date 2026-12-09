/* Run on disposable files created by this test. No application data is used. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include "sqlite3.h"

static void require(int condition, const char *operation) {
    if (!condition) {
        fprintf(stderr, "Failed: %s\n", operation);
        exit(1);
    }
}

static sqlite3 *open_with_key(const char *file, const char *key, int flags) {
    sqlite3 *db = NULL;
    require(sqlite3_open_v2(file, &db, flags, NULL) == SQLITE_OK, "open");
    require(sqlite3_key(db, key, (int)strlen(key)) == SQLITE_OK, "set test key");
    return db;
}

static void verify_value(sqlite3 *db, const char *sql, const char *expected) {
    sqlite3_stmt *stmt = NULL;
    require(sqlite3_prepare_v2(db, sql, -1, &stmt, NULL) == SQLITE_OK, "prepare");
    require(sqlite3_step(stmt) == SQLITE_ROW, "query row");
    const unsigned char *text = sqlite3_column_text(stmt, 0);
    require(text && strcmp((const char *)text, expected) == 0, sql);
    require(sqlite3_step(stmt) == SQLITE_DONE, "query end");
    require(sqlite3_finalize(stmt) == SQLITE_OK, "finalize");
}

int main(int argc, char **argv) {
    require(argc == 3 && (strcmp(argv[1], "create") == 0 || strcmp(argv[1], "read") == 0),
            "usage: fixture create|read TEMPORARY_TEST_DATABASE");
    const char *file = argv[2];
    const char *key = "public-fixture-key";
    if (strcmp(argv[1], "create") == 0) {
        require(access(file, F_OK) != 0, "test database must be new");
        sqlite3 *db = open_with_key(file, key, SQLITE_OPEN_CREATE | SQLITE_OPEN_READWRITE);
        require(sqlite3_exec(db, "CREATE TABLE probe(v TEXT); INSERT INTO probe VALUES ('sample');",
                             NULL, NULL, NULL) == SQLITE_OK, "create and insert");
        require(sqlite3_close(db) == SQLITE_OK, "close writer");
    }
    FILE *stream = fopen(file, "rb");
    unsigned char header[16];
    require(stream && fread(header, 1, sizeof(header), stream) == sizeof(header), "read file header");
    fclose(stream);
    require(memcmp(header, "SQLite format 3\0", sizeof(header)) != 0, "encrypted file header");

    sqlite3 *db = open_with_key(file, key, SQLITE_OPEN_READONLY);
    verify_value(db, "SELECT v FROM probe", "sample");
    verify_value(db, "PRAGMA integrity_check", "ok");
    verify_value(db, "PRAGMA cipher_page_size", "4096");
    verify_value(db, "PRAGMA kdf_iter", "256000");
    verify_value(db, "PRAGMA cipher_hmac_algorithm", "HMAC_SHA512");
    verify_value(db, "PRAGMA cipher_kdf_algorithm", "PBKDF2_HMAC_SHA512");
    require(sqlite3_close(db) == SQLITE_OK, "close reader");

    db = open_with_key(file, "deliberately-wrong-fixture-key", SQLITE_OPEN_READONLY);
    require(sqlite3_exec(db, "SELECT v FROM probe", NULL, NULL, NULL) == SQLITE_NOTADB,
            "wrong key must reject query with SQLITE_NOTADB");
    require(sqlite3_close(db) == SQLITE_OK, "close wrong-key reader");
    puts("SQLCipher fixture passed");
    return 0;
}
