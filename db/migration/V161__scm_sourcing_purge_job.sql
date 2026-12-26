-- V161__scm_sourcing_purge_job.sql: 협력사 지급 계좌를 파기하는 매일 작업의 행
-- 만든다. 손으로 고치지 않는다.
-- 이 작업의 서버 코드와 함께 합친다. 코드 없이 행만 있거나 행 없이 코드만 있으면 배치 시험이 실패한다.
 

SET NAMES utf8mb4;

INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(101, 'SCM_SOURCING_RETENTION_PURGE', '생산·소싱 보관 정리 (협력사 담당자 연락처와 지급 계좌 파기, 보관 기한 지난 서면·원장)', '생산·소싱 보관 정리 (협력사 담당자 연락처와 지급 계좌 파기, 보관 기한 지난 서면·원장)', 'SCM', 'APPLICATION', 'Y', 30, 10, '매일 04:15', 1440, 'Y', 0, 'Y', 'SYSTEM', 'FLYWAY:V161');
