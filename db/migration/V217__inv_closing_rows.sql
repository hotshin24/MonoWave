-- V217__inv_closing_rows.sql: 재고 월 마감의 기준 행
-- 상태 이력 대상 2개(등, 단일 출처 sys/data.py에 있고 시드에 없던 것)와 다음 달 행을 미리 만드는 작업
-- 매일 돌고 20일부터 말일에만 행을 만든다. 20일 전에는 할 일 없이 성공으로 끝난다. 날마다 돌아야 "빠진 실행" 감시가 1일~19일에 헛알림을 내지 않는다

SET NAMES utf8mb4;

INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102529, 1581, 'STATUS_HIST_TARGET', 'INV_FREEBIE_STOCK', '사은품 현재고', 'Freebie Stock', '사은품 현재고', 310, 'Y', 'SYSTEM', 'FLYWAY:V217'),
(102530, 1581, 'STATUS_HIST_TARGET', 'INV_MONTHLY_CLOSING', '재고 월 마감', 'Monthly Stock Closing', '재고 월 마감', 320, 'Y', 'SYSTEM', 'FLYWAY:V217');

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT,
    SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(72, 'INV_CLOSING', '재고 월 마감 행 만들기', '재고 월 마감 행 만들기', 'INV', 'APPLICATION', 'Y', 10, 5, '매일 00:15 (20일~말일에만 만듦)', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V217');
