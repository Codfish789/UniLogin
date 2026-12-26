package io.github.codfish789.unilogin.storage;

import java.util.ArrayList;
import java.util.List;

/**
 * Schema v1 DDL for all supported backends (SCHEMA.md §4). Names use the default
 * {@code unilogin_} prefix and are substituted with the validated configured prefix at load time.
 */
final class Ddl {
    private Ddl() {
    }

    static final String SQLITE = """
            CREATE TABLE IF NOT EXISTS unilogin_meta (
              meta_key    VARCHAR(64)  NOT NULL,
              meta_value  VARCHAR(255) NOT NULL,
              updated_at  BIGINT       NOT NULL,
              PRIMARY KEY (meta_key)
            );
            CREATE TABLE IF NOT EXISTS unilogin_accounts (
              id                   INTEGER PRIMARY KEY AUTOINCREMENT,
              username_lower       VARCHAR(32)  NOT NULL COLLATE BINARY,
              username_canonical   VARCHAR(32)  NOT NULL,
              uuid                 VARCHAR(36)  NULL COLLATE BINARY,
              offline_uuid         VARCHAR(36)  NULL COLLATE BINARY,
              auth_source          VARCHAR(16)  NOT NULL,
              password_hash        VARCHAR(100) NULL,
              register_ip          VARCHAR(45)  NOT NULL COLLATE BINARY,
              last_login_ip        VARCHAR(45)  NULL COLLATE BINARY,
              register_time        BIGINT       NOT NULL,
              last_login_time      BIGINT       NOT NULL DEFAULT 0,
              password_updated_at  BIGINT       NOT NULL DEFAULT 0,
              failed_attempts      INTEGER      NOT NULL DEFAULT 0,
              first_fail_time      BIGINT       NOT NULL DEFAULT 0,
              ban_until            BIGINT       NOT NULL DEFAULT 0,
              session_ip           VARCHAR(45)  NULL COLLATE BINARY,
              session_expire_time  BIGINT       NOT NULL DEFAULT 0,
              session_epoch        BIGINT       NOT NULL DEFAULT 0,
              updated_at           BIGINT       NOT NULL,
              CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
              CONSTRAINT ck_unilogin_accounts_source CHECK (
                (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
                OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
                OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
              )
            );
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
              ip_address      VARCHAR(45) NOT NULL COLLATE BINARY,
              failed_attempts INTEGER     NOT NULL DEFAULT 0,
              first_fail_time BIGINT      NOT NULL DEFAULT 0,
              ban_until       BIGINT      NOT NULL DEFAULT 0,
              updated_at      BIGINT      NOT NULL,
              PRIMARY KEY (ip_address)
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
              player_key       VARCHAR(64)  NOT NULL COLLATE BINARY,
              account_id       BIGINT       NULL,
              dimension        VARCHAR(128) NOT NULL,
              pos_x            DOUBLE       NOT NULL,
              pos_y            DOUBLE       NOT NULL,
              pos_z            DOUBLE       NOT NULL,
              yaw              REAL         NOT NULL,
              pitch            REAL         NOT NULL,
              inventory_backup BLOB         NULL,
              backup_format    VARCHAR(32)  NULL,
              backup_sha256    VARCHAR(64)  NULL COLLATE BINARY,
              created_at       BIGINT       NOT NULL,
              updated_at       BIGINT       NOT NULL,
              PRIMARY KEY (player_key),
              CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
                (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
                OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
              )
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
            """;

    static final String H2 = """
            CREATE TABLE IF NOT EXISTS unilogin_meta (
              meta_key    VARCHAR(64)  NOT NULL PRIMARY KEY,
              meta_value  VARCHAR(255) NOT NULL,
              updated_at  BIGINT       NOT NULL
            );
            CREATE TABLE IF NOT EXISTS unilogin_accounts (
              id                   BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
              username_lower       VARCHAR(32)  NOT NULL,
              username_canonical   VARCHAR(32)  NOT NULL,
              uuid                 VARCHAR(36)  NULL,
              offline_uuid         VARCHAR(36)  NULL,
              auth_source          VARCHAR(16)  NOT NULL,
              password_hash        VARCHAR(100) NULL,
              register_ip          VARCHAR(45)  NOT NULL,
              last_login_ip        VARCHAR(45)  NULL,
              register_time        BIGINT       NOT NULL,
              last_login_time      BIGINT       NOT NULL DEFAULT 0,
              password_updated_at  BIGINT       NOT NULL DEFAULT 0,
              failed_attempts      INTEGER      NOT NULL DEFAULT 0,
              first_fail_time      BIGINT       NOT NULL DEFAULT 0,
              ban_until            BIGINT       NOT NULL DEFAULT 0,
              session_ip           VARCHAR(45)  NULL,
              session_expire_time  BIGINT       NOT NULL DEFAULT 0,
              session_epoch        BIGINT       NOT NULL DEFAULT 0,
              updated_at           BIGINT       NOT NULL,
              CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
              CONSTRAINT ck_unilogin_accounts_source CHECK (
                (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
                OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
                OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
              )
            );
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
              ip_address      VARCHAR(45) NOT NULL PRIMARY KEY,
              failed_attempts INTEGER     NOT NULL DEFAULT 0,
              first_fail_time BIGINT      NOT NULL DEFAULT 0,
              ban_until       BIGINT      NOT NULL DEFAULT 0,
              updated_at      BIGINT      NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
              player_key       VARCHAR(64)  NOT NULL PRIMARY KEY,
              account_id       BIGINT       NULL,
              dimension        VARCHAR(128) NOT NULL,
              pos_x            DOUBLE       NOT NULL,
              pos_y            DOUBLE       NOT NULL,
              pos_z            DOUBLE       NOT NULL,
              yaw              REAL         NOT NULL,
              pitch            REAL         NOT NULL,
              inventory_backup BLOB         NULL,
              backup_format    VARCHAR(32)  NULL,
              backup_sha256    VARCHAR(64)  NULL,
              created_at       BIGINT       NOT NULL,
              updated_at       BIGINT       NOT NULL,
              CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
                (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
                OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
              )
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
            """;

    static final String MYSQL = """
            CREATE TABLE IF NOT EXISTS `unilogin_meta` (
              `meta_key`   VARCHAR(64)  NOT NULL,
              `meta_value` VARCHAR(255) NOT NULL,
              `updated_at` BIGINT       NOT NULL,
              PRIMARY KEY (`meta_key`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
            CREATE TABLE IF NOT EXISTS `unilogin_accounts` (
              `id`                  BIGINT       NOT NULL AUTO_INCREMENT,
              `username_lower`      VARCHAR(32)  NOT NULL,
              `username_canonical`  VARCHAR(32)  NOT NULL,
              `uuid`                VARCHAR(36)  NULL,
              `offline_uuid`        VARCHAR(36)  NULL,
              `auth_source`         VARCHAR(16)  NOT NULL,
              `password_hash`       VARCHAR(100) NULL,
              `register_ip`         VARCHAR(45)  NOT NULL,
              `last_login_ip`       VARCHAR(45)  NULL,
              `register_time`       BIGINT       NOT NULL,
              `last_login_time`     BIGINT       NOT NULL DEFAULT 0,
              `password_updated_at` BIGINT       NOT NULL DEFAULT 0,
              `failed_attempts`     INT          NOT NULL DEFAULT 0,
              `first_fail_time`     BIGINT       NOT NULL DEFAULT 0,
              `ban_until`           BIGINT       NOT NULL DEFAULT 0,
              `session_ip`          VARCHAR(45)  NULL,
              `session_expire_time` BIGINT       NOT NULL DEFAULT 0,
              `session_epoch`       BIGINT       NOT NULL DEFAULT 0,
              `updated_at`          BIGINT       NOT NULL,
              PRIMARY KEY (`id`),
              UNIQUE KEY `uq_unilogin_accounts_username_lower` (`username_lower`),
              UNIQUE KEY `uq_unilogin_accounts_uuid` (`uuid`),
              UNIQUE KEY `uq_unilogin_accounts_offline_uuid` (`offline_uuid`),
              KEY `idx_unilogin_accounts_register_ip` (`register_ip`),
              KEY `idx_unilogin_accounts_ban_until` (`ban_until`),
              CONSTRAINT `ck_unilogin_accounts_auth_source` CHECK (`auth_source` IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
              CONSTRAINT `ck_unilogin_accounts_source` CHECK (
                (`auth_source` = 'OFFLINE'          AND `uuid` IS NULL     AND `password_hash` IS NOT NULL)
                OR (`auth_source` = 'UNKNOWN'       AND `uuid` IS NOT NULL AND `password_hash` IS NOT NULL)
                OR (`auth_source` = 'PREMIUM_VERIFIED' AND `uuid` IS NOT NULL)
              )
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
            CREATE TABLE IF NOT EXISTS `unilogin_ip_bans` (
              `ip_address`      VARCHAR(45) NOT NULL,
              `failed_attempts` INT         NOT NULL DEFAULT 0,
              `first_fail_time` BIGINT      NOT NULL DEFAULT 0,
              `ban_until`       BIGINT      NOT NULL DEFAULT 0,
              `updated_at`      BIGINT      NOT NULL,
              PRIMARY KEY (`ip_address`),
              KEY `idx_unilogin_ip_bans_ban_until` (`ban_until`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
            CREATE TABLE IF NOT EXISTS `unilogin_pending_restore` (
              `player_key`       VARCHAR(64)  NOT NULL,
              `account_id`       BIGINT       NULL,
              `dimension`        VARCHAR(128) NOT NULL,
              `pos_x`            DOUBLE       NOT NULL,
              `pos_y`            DOUBLE       NOT NULL,
              `pos_z`            DOUBLE       NOT NULL,
              `yaw`              FLOAT        NOT NULL,
              `pitch`            FLOAT        NOT NULL,
              `inventory_backup` MEDIUMBLOB   NULL,
              `backup_format`    VARCHAR(32)  NULL,
              `backup_sha256`    VARCHAR(64)  NULL,
              `created_at`       BIGINT       NOT NULL,
              `updated_at`       BIGINT       NOT NULL,
              PRIMARY KEY (`player_key`),
              KEY `idx_unilogin_pending_restore_account` (`account_id`),
              KEY `idx_unilogin_pending_restore_updated_at` (`updated_at`),
              CONSTRAINT `ck_unilogin_pending_restore_backup` CHECK (
                (`inventory_backup` IS NULL AND `backup_format` IS NULL AND `backup_sha256` IS NULL)
                OR (`inventory_backup` IS NOT NULL AND `backup_format` IS NOT NULL AND `backup_sha256` IS NOT NULL)
              )
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
            """;

    static final String POSTGRESQL = """
            CREATE TABLE IF NOT EXISTS unilogin_meta (
              meta_key    VARCHAR(64)  PRIMARY KEY,
              meta_value  VARCHAR(255) NOT NULL,
              updated_at  BIGINT       NOT NULL
            );
            CREATE TABLE IF NOT EXISTS unilogin_accounts (
              id                   BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
              username_lower       VARCHAR(32)  COLLATE "C" NOT NULL,
              username_canonical   VARCHAR(32)  NOT NULL,
              uuid                 VARCHAR(36)  COLLATE "C" NULL,
              offline_uuid         VARCHAR(36)  COLLATE "C" NULL,
              auth_source          VARCHAR(16)  NOT NULL,
              password_hash        VARCHAR(100) NULL,
              register_ip          VARCHAR(45)  COLLATE "C" NOT NULL,
              last_login_ip        VARCHAR(45)  COLLATE "C" NULL,
              register_time        BIGINT       NOT NULL,
              last_login_time      BIGINT       NOT NULL DEFAULT 0,
              password_updated_at  BIGINT       NOT NULL DEFAULT 0,
              failed_attempts      INTEGER      NOT NULL DEFAULT 0,
              first_fail_time      BIGINT       NOT NULL DEFAULT 0,
              ban_until            BIGINT       NOT NULL DEFAULT 0,
              session_ip           VARCHAR(45)  COLLATE "C" NULL,
              session_expire_time  BIGINT       NOT NULL DEFAULT 0,
              session_epoch        BIGINT       NOT NULL DEFAULT 0,
              updated_at           BIGINT       NOT NULL,
              CONSTRAINT ck_unilogin_accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')),
              CONSTRAINT ck_unilogin_accounts_source CHECK (
                (auth_source = 'OFFLINE'          AND uuid IS NULL     AND password_hash IS NOT NULL)
                OR (auth_source = 'UNKNOWN'       AND uuid IS NOT NULL AND password_hash IS NOT NULL)
                OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)
              )
            );
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_username_lower ON unilogin_accounts (username_lower);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_uuid ON unilogin_accounts (uuid);
            CREATE UNIQUE INDEX IF NOT EXISTS uq_unilogin_accounts_offline_uuid ON unilogin_accounts (offline_uuid);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_register_ip ON unilogin_accounts (register_ip);
            CREATE INDEX IF NOT EXISTS idx_unilogin_accounts_ban_until ON unilogin_accounts (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_ip_bans (
              ip_address      VARCHAR(45) COLLATE "C" NOT NULL PRIMARY KEY,
              failed_attempts INTEGER     NOT NULL DEFAULT 0,
              first_fail_time BIGINT      NOT NULL DEFAULT 0,
              ban_until       BIGINT      NOT NULL DEFAULT 0,
              updated_at      BIGINT      NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_ip_bans_ban_until ON unilogin_ip_bans (ban_until);
            CREATE TABLE IF NOT EXISTS unilogin_pending_restore (
              player_key       VARCHAR(64)  COLLATE "C" NOT NULL PRIMARY KEY,
              account_id       BIGINT       NULL,
              dimension        VARCHAR(128) NOT NULL,
              pos_x            DOUBLE PRECISION NOT NULL,
              pos_y            DOUBLE PRECISION NOT NULL,
              pos_z            DOUBLE PRECISION NOT NULL,
              yaw              REAL         NOT NULL,
              pitch            REAL         NOT NULL,
              inventory_backup BYTEA        NULL,
              backup_format    VARCHAR(32)  NULL,
              backup_sha256    VARCHAR(64)  COLLATE "C" NULL,
              created_at       BIGINT       NOT NULL,
              updated_at       BIGINT       NOT NULL,
              CONSTRAINT ck_unilogin_pending_restore_backup CHECK (
                (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL)
                OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)
              )
            );
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_account ON unilogin_pending_restore (account_id);
            CREATE INDEX IF NOT EXISTS idx_unilogin_pending_restore_updated_at ON unilogin_pending_restore (updated_at);
            """;

    /** Splits DDL into individual statements, substituting the validated table prefix. */
    static List<String> statements(String backend, String prefix) {
        String raw;
        switch (backend) {
            case "MYSQL":
            case "MARIADB":
                raw = MYSQL;
                break;
            case "POSTGRESQL":
                raw = POSTGRESQL;
                break;
            case "H2":
                raw = H2;
                break;
            default:
                raw = SQLITE;
                break;
        }
        String replaced = raw.replace("unilogin_", prefix);
        List<String> out = new ArrayList<>();
        for (String part : replaced.split(";")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    /** The meta-table-only DDL (first statement). */
    static String metaStatement(String backend, String prefix) {
        return statements(backend, prefix).get(0);
    }

    /** Remaining DDL statements after the meta table. */
    static List<String> restStatements(String backend, String prefix) {
        List<String> all = statements(backend, prefix);
        return all.subList(1, all.size());
    }
}
