-- 납품 번호(delivery_no) DL-납품일-번호의 번호. 동시에 출고해도 겹치지 않게 시퀀스에서 받는다(테이블 정의서 5.8).
CREATE SEQUENCE delivery.sq_deliveries_no;

-- 납품 번호는 하나다(테이블 정의서 5.8).
ALTER TABLE delivery.deliveries ADD CONSTRAINT uq_deliveries_delivery_no UNIQUE (delivery_no);
