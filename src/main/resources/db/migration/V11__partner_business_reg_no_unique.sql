-- 사업자등록번호는 삭제된 거래처와도 겹치지 않는다 (API 명세서 1.9). 동시에 같은 번호로 등록해도 DB가 막는다. 번호 없는 거래처는 여럿일 수 있다.
CREATE UNIQUE INDEX ux_partners_business_reg_no ON partner.partners (business_reg_no) WHERE business_reg_no IS NOT NULL;
