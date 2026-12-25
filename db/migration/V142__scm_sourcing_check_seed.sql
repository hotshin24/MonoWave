-- V142__scm_sourcing_check_seed.sql: 발주·입고 매일 검증 작업 행과 협력사 연락처 보관 기간
-- 만든다. 손으로 고치지 않는다.
-- 이 작업의 서버 코드와 함께 합친다. 코드 없이 행만 있거나 행 없이 코드만 있으면 배치 시험이 실패한다.
 

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(104269, 1887, 'SOURCING_POLICY', 'SUPPLIER_CONTACT_RETENTION', '협력사 담당자 연락처 보관 기간', 'Supplier Contact Retention', '협력사 담당자 연락처 보관 기간', 120, 'N', '12', 'MONTH', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V142');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(100, 'SCM_SOURCING_DAILY_CHECK', '생산·소싱 매일 검증 (발주 라인 수량, 발주 제조국, 서면 발급, 협력사 업체 유형 등)', '생산·소싱 매일 검증 (발주 라인 수량, 발주 제조국, 서면 발급, 협력사 업체 유형 등)', 'SCM', 'APPLICATION', 'Y', 60, 10, '매일 06:10', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V142');
