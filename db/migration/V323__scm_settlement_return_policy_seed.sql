-- V323__scm_settlement_return_policy_seed.sql: 정산 정책값 1개(반품의 매출을 빼는 날)
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104016, 1811, 'SETTLEMENT_POLICY', 'RETURN_REVENUE_ON_REFUND_YN', '반품 매출 환불일 차감 여부', 'Return Revenue Deducted on Refund', '반품 매출 환불일 차감 여부', 130, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V323');
