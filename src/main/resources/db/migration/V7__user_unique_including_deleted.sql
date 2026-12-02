-- 로그인 ID와 역할 코드·이름은 삭제된 것과도 겹치지 않는다 (ADR-13).
-- 지운 계정·역할의 값을 새 계정·역할이 다시 쓰면, 그 값으로 남은 기록이 어느 쪽인지 알 수 없게 된다.
-- 지금 겹치는 값이 있으면 인덱스를 만들 수 없어 이 마이그레이션이 실패한다. 그때는 겹치는 행을 먼저 정리한다.

DROP INDEX auth.ux_users_login_id;
CREATE UNIQUE INDEX ux_users_login_id ON auth.users (login_id);

DROP INDEX auth.ux_roles_code;
CREATE UNIQUE INDEX ux_roles_code ON auth.roles (code);

DROP INDEX auth.ux_roles_name;
CREATE UNIQUE INDEX ux_roles_name ON auth.roles (name);
