-- 기준일 (확정 사항 #53, INV-58). 한 행만 두고 초기 재고를 넣기 전에 정한다.
CREATE TABLE inventory.cutover (
    id smallint NOT NULL,
    cutover_date date,
    set_by uuid,
    set_at timestamptz,
    version integer NOT NULL DEFAULT 0,
    CONSTRAINT pk_cutover PRIMARY KEY (id),
    CONSTRAINT ck_cutover_1 CHECK (id = 1)
);

COMMENT ON TABLE inventory.cutover IS '기준일 (한 행)';
COMMENT ON COLUMN inventory.cutover.id IS '항상 1';
COMMENT ON COLUMN inventory.cutover.cutover_date IS '기준일 (아직 안 정했으면 NULL)';
COMMENT ON COLUMN inventory.cutover.set_by IS '정한 사람';
COMMENT ON COLUMN inventory.cutover.set_at IS '정한 시각';
COMMENT ON COLUMN inventory.cutover.version IS '버전(낙관적 잠금)';

INSERT INTO inventory.cutover (id) VALUES (1);
