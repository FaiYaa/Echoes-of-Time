-- 用户账号表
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
