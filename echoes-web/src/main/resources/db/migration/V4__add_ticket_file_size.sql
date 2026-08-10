-- 客户端声明的字节数：receive 阶段按 (provider, objectKey) 查出这一列，传给存储实现当写入上限，
-- 顶住"未受限写入"——之前这一列压根不存在，PUT 端点对字节数没有任何上限。
ALTER TABLE media_upload_ticket ADD COLUMN file_size BIGINT;

COMMENT ON COLUMN media_upload_ticket.file_size IS '客户端声明的字节数；查不到票据（可能已过期）时改用一个兜底上限，不放任无限';

-- V3 里 storage_provider 的 DEFAULT 'local' 只是为了给回填的历史行兜底，回填完成后必须撤掉：
-- 留着的话，切到 oss 之后任何忘了显式设置 provider 的写入会静默落成 local，
-- 造出一批 storage_provider 与字节实际所在存储对不上的行。
ALTER TABLE media_item ALTER COLUMN storage_provider DROP DEFAULT;
