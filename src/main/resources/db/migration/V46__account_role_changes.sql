-- 변경 이력에 계정(역할 배정·사용 여부)과 역할(권한)을 남긴다(MS10). 쌓기만 하고 고치지 않는다.
CREATE TABLE auth.user_changes (
    id uuid NOT NULL DEFAULT uuidv7(),
    user_id uuid NOT NULL,
    field_name varchar(50) NOT NULL,
    old_value text,
    new_value text,
    changed_by uuid NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_changes PRIMARY KEY (id),
    CONSTRAINT fk_user_changes_user_id FOREIGN KEY (user_id) REFERENCES auth.users (id)
);
CREATE INDEX ix_user_changes_user_id ON auth.user_changes (user_id);

CREATE TABLE auth.role_changes (
    id uuid NOT NULL DEFAULT uuidv7(),
    role_id uuid NOT NULL,
    field_name varchar(50) NOT NULL,
    old_value text,
    new_value text,
    changed_by uuid NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_role_changes PRIMARY KEY (id),
    CONSTRAINT fk_role_changes_role_id FOREIGN KEY (role_id) REFERENCES auth.roles (id)
);
CREATE INDEX ix_role_changes_role_id ON auth.role_changes (role_id);

COMMENT ON TABLE auth.user_changes IS '계정 변경 이력(역할 배정·사용 여부)';
COMMENT ON COLUMN auth.user_changes.id IS 'ID (UUID v7, 앱에서 생성. DB 기본값도 v7, PostgreSQL 18)';
COMMENT ON COLUMN auth.user_changes.user_id IS '계정';
COMMENT ON COLUMN auth.user_changes.field_name IS '변경 항목(roleId 역할 id, isActive true·false)';
COMMENT ON COLUMN auth.user_changes.old_value IS '이전 값';
COMMENT ON COLUMN auth.user_changes.new_value IS '새 값';
COMMENT ON COLUMN auth.user_changes.changed_by IS '변경자';
COMMENT ON COLUMN auth.user_changes.changed_at IS '변경 시각';
COMMENT ON TABLE auth.role_changes IS '역할 변경 이력(권한)';
COMMENT ON COLUMN auth.role_changes.id IS 'ID (UUID v7, 앱에서 생성. DB 기본값도 v7, PostgreSQL 18)';
COMMENT ON COLUMN auth.role_changes.role_id IS '역할';
COMMENT ON COLUMN auth.role_changes.field_name IS '변경 항목(permissions 권한 코드를 쉼표로 이은 목록, 코드 순)';
COMMENT ON COLUMN auth.role_changes.old_value IS '이전 값';
COMMENT ON COLUMN auth.role_changes.new_value IS '새 값';
COMMENT ON COLUMN auth.role_changes.changed_by IS '변경자';
COMMENT ON COLUMN auth.role_changes.changed_at IS '변경 시각';
