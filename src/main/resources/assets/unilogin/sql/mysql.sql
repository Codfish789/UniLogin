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
