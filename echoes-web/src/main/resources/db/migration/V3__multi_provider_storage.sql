-- 一个对象存在哪个存储里，必须逐行记录：切换 provider 后存量行仍要能读出来
ALTER TABLE media_item ADD COLUMN storage_provider VARCHAR(32) NOT NULL DEFAULT 'local';
ALTER TABLE media_item ADD COLUMN poster_provider  VARCHAR(32);
ALTER TABLE media_item RENAME COLUMN thumbnail_key TO poster_key;
UPDATE media_item SET poster_provider = 'local' WHERE poster_key IS NOT NULL;

COMMENT ON COLUMN media_item.storage_provider IS '原文件所在存储；读取时按它分发，不看全局配置';
COMMENT ON COLUMN media_item.poster_key IS '客户端上传的封面帧对象键；仅视频与 HEIC 需要，为空表示没有';
COMMENT ON COLUMN media_item.poster_provider IS '封面帧所在存储；为空表示没有封面帧';

-- 直传会产生孤儿对象（申请了 URL、传了字节、从没提交），靠这张表能查出来
CREATE TABLE media_upload_ticket
(
    id               BIGSERIAL PRIMARY KEY,
    owner_id         BIGINT       NOT NULL REFERENCES user_account (id),
    storage_provider VARCHAR(32)  NOT NULL,
    object_key       VARCHAR(512) NOT NULL,
    content_hash     VARCHAR(64)  NOT NULL,
    purpose          VARCHAR(16)  NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    expires_at       TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    -- 重复申请同一内容是常态（客户端重试），做成幂等更新而不是插重复行
    CONSTRAINT uk_media_upload_ticket_object UNIQUE (storage_provider, object_key)
);
CREATE INDEX idx_media_upload_ticket_orphan ON media_upload_ticket (status, expires_at);

COMMENT ON TABLE media_upload_ticket IS '直传票据；PENDING 且已过期的即孤儿对象，可安全清理';
COMMENT ON COLUMN media_upload_ticket.purpose IS 'ORIGINAL=原文件, POSTER=封面帧';
COMMENT ON COLUMN media_upload_ticket.status IS 'PENDING=已签发未提交, COMMITTED=已入库';
