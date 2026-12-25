-- V101__mbr_product_notification_seed.sql: 재입고 알림 정책값 5개, 배치 작업 2개, 알림 문구 2개
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 
-- 넣지 않은 것: 앱 푸시 문구와 가격 인하 알림(앱을 낼 때), 종류별 수신 설정(회원 개인 설정을 열 때).

SET NAMES utf8mb4;

-- 정책값
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(100588, 1055, 'MEMBER_POLICY', 'RESTOCK_SENT_RETENTION', '재입고 알림 발송 뒤 보관 기간', 'Restock Notification Retention After Sending', '재입고 알림 발송 뒤 보관 기간', 120, 'N', '30', 'DAY', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V101'),
(100589, 1055, 'MEMBER_POLICY', 'RESTOCK_REQUEST_VALID_PERIOD', '재입고 알림 신청 유효 기간', 'Restock Request Valid Period', '재입고 알림 신청 유효 기간', 130, 'Y', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V101'),
(100590, 1055, 'MEMBER_POLICY', 'RESTOCK_REQUEST_MAX_COUNT', '회원당 재입고 알림 신청 최대 개수', 'Max Restock Requests per Member', '회원당 재입고 알림 신청 최대 개수', 140, 'Y', '50', 'PIECE', 'INTEGER', '1', '500', 'SYSTEM', 'FLYWAY:V101'),
(100591, 1055, 'MEMBER_POLICY', 'RESTOCK_SEND_MULTIPLIER', '재입고 알림 발송 배수', 'Restock Notification Send Multiplier', '재입고 알림 발송 배수', 150, 'Y', '5', 'MULTIPLE', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V101');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102412, 1547, 'STOCK_POLICY', 'RESTOCK_NOTIFY_MIN_QTY', '재입고 알림 기준 수량', 'Restock Notification Min Quantity', '재입고 알림 기준 수량', 40, 'N', '3', 'PIECE', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V101');

-- 배치 작업
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(88, 'MBR_PRODUCT_NOTIFICATION_SEND', '재입고·발매 알림 보내기 (신청 순, 입고 수량 × 배수까지)', '재입고·발매 알림 보내기 (신청 순, 입고 수량 × 배수까지)', 'MBR', 'APPLICATION', 'Y', 10, 5, '5분마다', 5, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V101'),
(89, 'MBR_PRODUCT_NOTIFICATION_PURGE', '상품 알림 신청 정리 (보낸 뒤 30일, 보내지 않은 신청의 기한)', '상품 알림 신청 정리 (보낸 뒤 30일, 보내지 않은 신청의 기한)', 'MBR', 'APPLICATION', 'Y', 30, 10, '매일 04:15', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V101');

-- 알림 문구. 업체 코드는 1차 시드와 같은 예시이고 카카오 검수는 [확인 필요: 알림 업체 계약]
INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(118, 'MBR_RESTOCK', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'restock_v1', NULL, '[예시몰] 기다리시던 #{상품명} #{옵션명}이(가) 다시 들어왔습니다. 수량이 적어 곧 품절될 수 있습니다. 내 계정에서 신청을 취소할 수 있습니다.', 'SYSTEM', 'FLYWAY:V101'),
(119, 'MBR_LAUNCH', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'launch_v1', NULL, '[예시몰] 신청하신 #{상품명} #{컬러명}의 판매가 시작되었습니다. 내 계정에서 신청을 취소할 수 있습니다.', 'SYSTEM', 'FLYWAY:V101');
