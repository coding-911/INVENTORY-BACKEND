-- 구성 묶음 코드는 삭제된 것까지 하나(ADR-13), 한 묶음에 같은 구성품은 한 줄, 묶음 납품은 세트 수가 함께 있다(#90).
CREATE UNIQUE INDEX ux_bundles_bundle_code ON product.bundles (bundle_code);
ALTER TABLE product.bundle_components
    ADD CONSTRAINT uq_bundle_components_bundle_id_product_id UNIQUE (bundle_id, product_id);
ALTER TABLE delivery.deliveries ADD CONSTRAINT ck_deliveries_3
    CHECK ((bundle_id IS NULL AND bundle_set_quantity IS NULL) OR (bundle_id IS NOT NULL AND bundle_set_quantity > 0));
-- 구성품을 세트당 수량 × 세트 수보다 줄여 보낸 묶음 납품. 묶음 구성이 나중에 바뀌어도 그때 판단이 남게 저장한다.
ALTER TABLE delivery.deliveries ADD COLUMN component_shortage boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN delivery.deliveries.component_shortage IS '구성품 부족';
