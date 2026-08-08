-- 媒体项：一条记录 = 某个用户的一份已备份照片或视频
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
    thumbnail_key      VARCHAR(512),
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    -- 去重的唯一事实来源：同一个人上传同样的内容只会有一条记录
    CONSTRAINT uk_media_item_owner_hash UNIQUE (owner_id, content_hash)
);

-- 网格列表的唯一查询形态：按归属过滤 + 拍摄时间倒序 + id 倒序，游标分页全靠它走索引
CREATE INDEX idx_media_item_owner_captured ON media_item (owner_id, captured_at DESC, id DESC);

COMMENT ON TABLE media_item IS '媒体项：用户已备份的照片/视频';
COMMENT ON COLUMN media_item.content_hash IS '原文件内容的 SHA-256（小写十六进制），去重与完整性校验依据';
COMMENT ON COLUMN media_item.kind IS 'IMAGE=照片, VIDEO=视频';
COMMENT ON COLUMN media_item.captured_at IS '排序用的拍摄时间，已截断到毫秒以与分页游标精度一致';
COMMENT ON COLUMN media_item.captured_at_source IS 'CLIENT=客户端提供, EXIF=文件元数据, FALLBACK=退回上传时刻';
COMMENT ON COLUMN media_item.storage_key IS '原文件在 MediaStorage 中的键';
COMMENT ON COLUMN media_item.thumbnail_key IS '缩略图的键；为空表示这一项没有缩略图（如无封面帧的视频）';
