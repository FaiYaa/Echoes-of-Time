-- 首次部署的完整数据库结构。项目尚未上线，因此不保留演进过程中的中间迁移。

CREATE TABLE user_account
(
    id         BIGSERIAL PRIMARY KEY,
    username   VARCHAR(64)  NOT NULL,
    password   VARCHAR(128) NOT NULL,
    nickname   VARCHAR(64),
    role       VARCHAR(32)  NOT NULL DEFAULT 'USER',
    enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_user_account_username UNIQUE (username)
);

COMMENT ON TABLE user_account IS '用户账号';
COMMENT ON COLUMN user_account.password IS 'BCrypt 加密后的密码';
COMMENT ON COLUMN user_account.role IS 'ADMIN=管理员, USER=家庭成员';
COMMENT ON COLUMN user_account.enabled IS '停用后无法登录';

CREATE TABLE media_item
(
    id                 BIGSERIAL PRIMARY KEY,
    owner_id           BIGINT       NOT NULL REFERENCES user_account (id),
    content_hash       VARCHAR(64)  NOT NULL,
    kind               VARCHAR(16)  NOT NULL,
    original_filename  VARCHAR(255) NOT NULL,
    content_type       VARCHAR(128) NOT NULL,
    file_size          BIGINT       NOT NULL,
    width              INTEGER,
    height             INTEGER,
    captured_at        TIMESTAMPTZ  NOT NULL,
    captured_at_source VARCHAR(16)  NOT NULL,
    storage_key        VARCHAR(512) NOT NULL,
    storage_provider   VARCHAR(32)  NOT NULL,
    poster_key         VARCHAR(512),
    poster_provider    VARCHAR(32),
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_media_item_owner_hash UNIQUE (owner_id, content_hash)
);

CREATE INDEX idx_media_item_owner_captured ON media_item (owner_id, captured_at DESC, id DESC);

COMMENT ON TABLE media_item IS '媒体项：用户已备份的照片/视频';
COMMENT ON COLUMN media_item.content_hash IS '原文件内容的 SHA-256（小写十六进制），去重与完整性校验依据';
COMMENT ON COLUMN media_item.kind IS 'IMAGE=照片, VIDEO=视频';
COMMENT ON COLUMN media_item.captured_at IS '排序用的拍摄时间，已截断到毫秒以与分页游标精度一致';
COMMENT ON COLUMN media_item.captured_at_source IS 'CLIENT=客户端提供, EXIF=文件元数据, FALLBACK=退回上传时刻';
COMMENT ON COLUMN media_item.storage_key IS '原文件在 MediaStorage 中的键';
COMMENT ON COLUMN media_item.storage_provider IS '原文件所在存储；读取时按它分发，不看全局配置';
COMMENT ON COLUMN media_item.poster_key IS '客户端上传的封面帧对象键；仅视频与 HEIC 需要，为空表示没有';
COMMENT ON COLUMN media_item.poster_provider IS '封面帧所在存储；为空表示没有封面帧';

CREATE TABLE media_upload_ticket
(
    id               BIGSERIAL PRIMARY KEY,
    owner_id         BIGINT       NOT NULL REFERENCES user_account (id),
    storage_provider VARCHAR(32)  NOT NULL,
    object_key       VARCHAR(512) NOT NULL,
    content_hash     VARCHAR(64)  NOT NULL,
    purpose          VARCHAR(16)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    file_size        BIGINT,
    expires_at       TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uk_media_upload_ticket_object UNIQUE (storage_provider, object_key)
);

CREATE INDEX idx_media_upload_ticket_orphan ON media_upload_ticket (status, expires_at);

COMMENT ON TABLE media_upload_ticket IS '直传票据；PENDING 且已过期的即孤儿对象，可安全清理';
COMMENT ON COLUMN media_upload_ticket.purpose IS 'ORIGINAL=原文件, POSTER=封面帧';
COMMENT ON COLUMN media_upload_ticket.status IS 'PENDING=已签发未提交, COMMITTED=已入库';
COMMENT ON COLUMN media_upload_ticket.file_size IS '客户端声明的字节数；查不到票据（可能已过期）时改用一个兜底上限，不放任无限';