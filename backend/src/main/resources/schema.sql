-- MyZone 数据库结构(MySQL 8),全部 IF NOT EXISTS,可重复执行
CREATE TABLE IF NOT EXISTS `user` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `username`     VARCHAR(64)  NOT NULL,
    `password_hash` VARCHAR(100) NOT NULL,
    `role`         VARCHAR(16)  NOT NULL DEFAULT 'USER',
    `quota_bytes`  BIGINT       NOT NULL DEFAULT 10737418240,
    `used_bytes`   BIGINT       NOT NULL DEFAULT 0,
    `dek_wrapped`  TEXT         NULL COMMENT '被根密钥包裹的用户数据加密密钥',
    `status`       TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0禁用',
    `token_version` INT         NOT NULL DEFAULT 0 COMMENT '令牌版本号,改密/登出/禁用后递增使旧令牌失效',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS `file_info` (
    `id`          BIGINT        NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT        NOT NULL,
    `parent_id`   BIGINT        NULL COMMENT 'NULL 表示位于用户根目录',
    `name`        VARCHAR(255)  NOT NULL,
    `is_folder`   TINYINT(1)    NOT NULL DEFAULT 0,
    `size`        BIGINT        NOT NULL DEFAULT 0,
    `mime`        VARCHAR(128)  NULL,
    `category`    VARCHAR(16)   NOT NULL DEFAULT 'OTHER',
    `storage_key` VARCHAR(128)  NULL COMMENT 'MinIO 对象键(文件)',
    `nonce`       VARCHAR(24)   NULL COMMENT '文件加密随机数(base64, 12B)',
    `sha256`      VARCHAR(64)   NULL COMMENT '明文 SHA-256(异步计算)',
    `thumb_key`   VARCHAR(128)  NULL COMMENT 'MinIO 对象键(缩略图)',
    `thumb_size`  BIGINT        NULL COMMENT '缩略图明文大小',
    `playable`    TINYINT(1)    NULL COMMENT '浏览器可直播(ffprobe 探测):1可 0需转码 NULL未探测',
    `transcode_status`  TINYINT  NULL COMMENT '转码:NULL/0无 1排队 2进行中 3完成 4失败',
    `transcode_progress` INT    NULL COMMENT '转码进度 0-100',
    `transcode_key`     VARCHAR(128) NULL COMMENT '转码版对象键',
    `transcode_nonce`   VARCHAR(24)  NULL COMMENT '转码版随机数',
    `transcode_size`    BIGINT       NULL COMMENT '转码版明文大小',
    `status`      TINYINT       NOT NULL DEFAULT 0 COMMENT '0正常 1回收站',
    `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted_at`  DATETIME      NULL,
    PRIMARY KEY (`id`),
    KEY `idx_file_user_parent` (`user_id`, `parent_id`, `status`),
    KEY `idx_file_user_category` (`user_id`, `category`, `status`),
    KEY `idx_file_user_status` (`user_id`, `status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS `upload_task` (
    `id`             VARCHAR(40)  NOT NULL COMMENT '上传任务 UUID',
    `user_id`        BIGINT       NOT NULL,
    `name`           VARCHAR(255) NOT NULL,
    `parent_id`      BIGINT       NULL,
    `total_size`     BIGINT       NOT NULL,
    `chunk_size`     BIGINT       NOT NULL,
    `total_chunks`   INT          NOT NULL,
    `uploaded`       TEXT         NULL COMMENT '已上传分片序号 CSV',
    `object_key`     VARCHAR(128) NOT NULL,
    `nonce`          VARCHAR(24)  NOT NULL,
    `status`         TINYINT      NOT NULL DEFAULT 0 COMMENT '0上传中 1已完成 2已取消',
    `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_task_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS `share` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`        BIGINT       NOT NULL,
    `file_id`        BIGINT       NOT NULL,
    `token`          VARCHAR(48)  NOT NULL,
    `extract_code`   VARCHAR(16)  NULL,
    `expire_at`      DATETIME     NULL,
    `status`         TINYINT      NOT NULL DEFAULT 0 COMMENT '0有效 1已取消',
    `view_count`     INT          NOT NULL DEFAULT 0,
    `download_count` INT          NOT NULL DEFAULT 0,
    `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_share_token` (`token`),
    KEY `idx_share_user` (`user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS `invite_code` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `code`       VARCHAR(16) NOT NULL,
    `created_by` BIGINT      NULL,
    `used_by`    BIGINT      NULL,
    `used_at`    DATETIME    NULL,
    `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_invite_code` (`code`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
