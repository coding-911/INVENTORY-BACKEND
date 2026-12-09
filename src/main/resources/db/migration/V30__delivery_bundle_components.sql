-- 구성 묶음 납품 때의 구성(#90). 묶음 구성이 나중에 바뀌거나 사용 중지돼도 그 회차의 정정·표시는 이 구성을 쓴다.
CREATE TABLE delivery.delivery_bundle_components (
    delivery_id uuid NOT NULL,
    product_id uuid NOT NULL,
    quantity_per_set integer NOT NULL,
    CONSTRAINT pk_delivery_bundle_components PRIMARY KEY (delivery_id, product_id),
    CONSTRAINT ck_delivery_bundle_components_1 CHECK (quantity_per_set > 0)
);
ALTER TABLE delivery.delivery_bundle_components ADD CONSTRAINT fk_delivery_bundle_components_delivery_id FOREIGN KEY (delivery_id) REFERENCES delivery.deliveries (id);
ALTER TABLE delivery.delivery_bundle_components ADD CONSTRAINT fk_delivery_bundle_components_product_id FOREIGN KEY (product_id) REFERENCES product.products (id);
CREATE INDEX ix_delivery_bundle_components_product_id ON delivery.delivery_bundle_components (product_id);
COMMENT ON TABLE delivery.delivery_bundle_components IS '납품 회차 묶음 구성';
COMMENT ON COLUMN delivery.delivery_bundle_components.delivery_id IS '납품 회차';
COMMENT ON COLUMN delivery.delivery_bundle_components.product_id IS '구성품';
COMMENT ON COLUMN delivery.delivery_bundle_components.quantity_per_set IS '세트당 수량';

-- 이미 있는 묶음 납품은 지금 묶음 구성으로 채운다.
INSERT INTO delivery.delivery_bundle_components (delivery_id, product_id, quantity_per_set)
SELECT d.id, bc.product_id, bc.quantity_per_set
FROM delivery.deliveries d
JOIN product.bundle_components bc ON bc.bundle_id = d.bundle_id;
