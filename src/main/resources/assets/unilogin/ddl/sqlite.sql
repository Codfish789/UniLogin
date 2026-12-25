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
```