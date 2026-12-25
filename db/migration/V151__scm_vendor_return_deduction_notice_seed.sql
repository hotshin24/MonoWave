-- V151__scm_vendor_return_deduction_notice_seed.sql: 업체 반품 감액 서면 3칸의 데이터 변경 대상
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(105914, 1601, 'DATA_CHANGE_TARGET', 'DCT_0171', '업체 반품 · 근거 감액 조건 키', 'Vendor Return · Deduction Condition Key', '업체 반품 · 근거 감액 조건 키', 1710, 'N', 'SCM_VENDOR_RETURN', 'DEDUCTION_CONDITION_KEY_VAL', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V151'),
(105915, 1601, 'DATA_CHANGE_TARGET', 'DCT_0172', '업체 반품 · 감액 서면 발급 일시', 'Vendor Return · Deduction Notice Issued At', '업체 반품 · 감액 서면 발급 일시', 1720, 'N', 'SCM_VENDOR_RETURN', 'DEDUCTION_NOTICE_ISSUED_AT', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V151'),
(105916, 1601, 'DATA_CHANGE_TARGET', 'DCT_0173', '업체 반품 · 감액 서면 경로', 'Vendor Return · Deduction Notice File Path', '업체 반품 · 감액 서면 경로', 1730, 'N', 'SCM_VENDOR_RETURN', 'DEDUCTION_NOTICE_FILE_URL', 'VALUE', '4차', NULL, 'SYSTEM', 'FLYWAY:V151');
