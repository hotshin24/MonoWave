-- V314__scm_settlement_account_seed.sql: 정산 계정 3개(선수금, 선급비용, 미지급금)와 정책값 2개(부가세 끝수, PG 수수료의 달)
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104009, 1809, 'SETTLEMENT_ACCOUNT', 'ADVANCE_RECEIVED', '선수금', 'Advance Received', '선수금', 290, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104010, 1809, 'SETTLEMENT_ACCOUNT', 'PREPAID_EXPENSE', '선급비용', 'Prepaid Expense', '선급비용', 300, 'Y', NULL, '차변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104011, 1809, 'SETTLEMENT_ACCOUNT', 'OTHER_PAYABLE', '미지급금', 'Other Payable', '미지급금', 310, 'Y', NULL, '대변', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104013, 1811, 'SETTLEMENT_POLICY', 'VAT_ROUND_HALF_UP_YN', '부가세 원 미만 반올림 여부', 'VAT Half-Up Rounding', '부가세 원 미만 반올림 여부', 110, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V314'),
(104014, 1811, 'SETTLEMENT_POLICY', 'PG_FEE_ON_PAYOUT_MONTH_YN', 'PG 수수료 입금월 인식 여부', 'PG Fee Recognized in Payout Month', 'PG 수수료 입금월 인식 여부', 120, 'Y', 'N', 'NONE', 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V314');
