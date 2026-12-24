-- V92__prm_review_seed.sql: 상품평 정책값 26개, 세부 평가 항목 4개, 상태 이력 대상, 메뉴·권한 3개, 배치 작업 5개, 알림 문구 5개
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 
-- 넣지 않은 것: 권리침해의 저절로 공개·삭제(보류), 판매자 답글의 변경 기록 대상(답글을 열 때).

SET NAMES utf8mb4;

-- REVIEW_POLICY 정책값
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1731, 'REVIEW_POLICY', '리뷰 정책 기준값', 'Review Policy Threshold', 'PRM', '정책값', 'TEXT', '단위', 'CODE', 'POLICY_UNIT', '값 형식', 'CODE', 'ATTR_VALUE_TYPE', '허용 최소', 'TEXT', '허용 최대', 'TEXT', '리뷰 정책 기준값', 'SYSTEM', 'FLYWAY:V92');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103399, 1731, 'REVIEW_POLICY', 'REVIEW_WRITE_PERIOD', '리뷰 작성·수정 기한', 'Review Write Period', '리뷰 작성·수정 기한', 10, 'Y', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103400, 1731, 'REVIEW_POLICY', 'REVIEW_MIN_BODY_LENGTH', '리뷰 본문 최소 글자 수', 'Review Minimum Body Length', '리뷰 본문 최소 글자 수', 20, 'Y', '10', 'PIECE', 'INTEGER', '1', '100', 'SYSTEM', 'FLYWAY:V92'),
(103401, 1731, 'REVIEW_POLICY', 'REVIEW_MEDIA_MAX_CNT', '리뷰 미디어 최대 개수', 'Review Media Maximum Count', '리뷰 미디어 최대 개수', 30, 'Y', '5', 'PIECE', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V92'),
(103402, 1731, 'REVIEW_POLICY', 'REVIEW_VIDEO_MAX_CNT', '리뷰 영상 최대 개수', 'Review Video Maximum Count', '리뷰 영상 최대 개수', 40, 'Y', '0', 'PIECE', 'INTEGER', '0', '5', 'SYSTEM', 'FLYWAY:V92'),
(103403, 1731, 'REVIEW_POLICY', 'REVIEW_REPORT_HIDE_CNT', '신고 누적 자동 숨김 기준', 'Review Report Hide Count', '신고 누적 자동 숨김 기준', 50, 'Y', '5', 'COUNT', 'INTEGER', '2', '100', 'SYSTEM', 'FLYWAY:V92'),
(103404, 1731, 'REVIEW_POLICY', 'REVIEW_AGGREGATE_INTERVAL', '상품 리뷰 캐시 갱신 주기', 'Review Aggregate Interval', '상품 리뷰 캐시 갱신 주기', 60, 'N', '10', 'MINUTE', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V92'),
(103405, 1731, 'REVIEW_POLICY', 'REVIEW_DELETED_CONTENT_RETENTION', '삭제 리뷰 내용 보관 기간', 'Deleted Review Content Retention', '삭제 리뷰 내용 보관 기간', 70, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103406, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_PERIOD', '권리침해 임시조치 기간', 'Review Temporary Measure Period', '권리침해 임시조치 기간', 80, 'Y', '30', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V92'),
(103407, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_ALERT_DAYS', '임시조치 만료 사전 알림 일수', 'Review Temporary Measure Alert Days', '임시조치 만료 사전 알림 일수', 90, 'Y', '3', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103408, 1731, 'REVIEW_POLICY', 'REVIEW_HIDDEN_MEDIA_RETENTION', '숨김 리뷰 미디어 파일 보관 기간', 'Hidden Review Media Retention', '숨김 리뷰 미디어 파일 보관 기간', 100, 'N', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103439, 1731, 'REVIEW_POLICY', 'REVIEW_MEDIA_MAX_SIZE', '리뷰 사진 최대 크기', 'Review Media Maximum Size', '리뷰 사진 최대 크기', 110, 'Y', '10', 'MEGABYTE', 'INTEGER', '1', '20', 'SYSTEM', 'FLYWAY:V92'),
(103440, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_FIRST_ALERT_DAYS', '임시조치 첫 만료 알림 일수', 'Review Temporary Measure First Alert Days', '임시조치 첫 만료 알림 일수', 120, 'Y', '7', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103441, 1731, 'REVIEW_POLICY', 'REVIEW_TEMP_MEASURE_ESCALATION_DAYS', '임시조치 최고 관리자 이관 일수', 'Review Temporary Measure Escalation Days', '임시조치 최고 관리자 이관 일수', 130, 'Y', '1', 'DAY', 'INTEGER', '1', '29', 'SYSTEM', 'FLYWAY:V92'),
(103442, 1731, 'REVIEW_POLICY', 'REVIEW_OBJECTION_PERIOD', '리뷰 이의신청 기간', 'Review Objection Period', '리뷰 이의신청 기간', 140, 'N', '90', 'DAY', 'INTEGER', '1', '365', 'SYSTEM', 'FLYWAY:V92'),
(103443, 1731, 'REVIEW_POLICY', 'REVIEW_REJECTED_MEDIA_RETENTION', '이의 기각 리뷰 미디어 보관 기간', 'Rejected Review Media Retention', '이의 기각 리뷰 미디어 보관 기간', 150, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103444, 1731, 'REVIEW_POLICY', 'REVIEW_ADMIN_DELETED_MEDIA_RETENTION', '관리자 삭제 리뷰 미디어 보관 기간', 'Administrator Deleted Review Media Retention', '관리자 삭제 리뷰 미디어 보관 기간', 160, 'N', '30', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103445, 1731, 'REVIEW_POLICY', 'REVIEW_REMOVED_MEDIA_HOLD_PERIOD', '뺀 사진 예외 보존 최대 기간', 'Removed Review Media Hold Period', '뺀 사진 예외 보존 최대 기간', 170, 'N', '30', 'DAY', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V92'),
(103446, 1731, 'REVIEW_POLICY', 'REVIEW_FALSE_REPORT_LIMIT', '허위 신고 제외 기준 횟수', 'Review False Report Limit', '허위 신고 제외 기준 횟수', 180, 'Y', '6', 'COUNT', 'INTEGER', '2', '20', 'SYSTEM', 'FLYWAY:V92'),
(103447, 1731, 'REVIEW_POLICY', 'REVIEW_FALSE_REPORT_PERIOD', '허위 신고 집계 기간', 'Review False Report Period', '허위 신고 집계 기간', 190, 'Y', '2', 'MONTH', 'INTEGER', '1', '36', 'SYSTEM', 'FLYWAY:V92'),
(103448, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_GUARD_YN', '도움돼요 조작 방지 사용 여부', 'Review Helpful Guard Flag', '도움돼요 조작 방지 사용 여부', 200, 'Y', 'N', NULL, 'YN', NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103449, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_BURST_MEMBER_CNT', '도움돼요 몰림 기준 회원 수', 'Helpful Burst Member Count', '도움돼요 몰림 기준 회원 수', 210, 'Y', '40', 'COUNT', 'INTEGER', '5', '1000', 'SYSTEM', 'FLYWAY:V92'),
(103450, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_BURST_MINUTES', '도움돼요 몰림 시간', 'Helpful Burst Minutes', '도움돼요 몰림 시간', 220, 'Y', '90', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V92'),
(103451, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_NEW_MEMBER_DAYS', '도움돼요 새 회원 기준 기간', 'Helpful New Member Days', '도움돼요 새 회원 기준 기간', 230, 'Y', '14', 'DAY', 'INTEGER', '1', '90', 'SYSTEM', 'FLYWAY:V92'),
(103452, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_NEW_MEMBER_RATE', '도움돼요 새 회원 비율 한도', 'Helpful New Member Rate', '도움돼요 새 회원 비율 한도', 240, 'Y', '60', 'PERCENT', 'INTEGER', '1', '99', 'SYSTEM', 'FLYWAY:V92'),
(103453, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_DAILY_LIMIT', '회원별 하루 도움돼요 한도', 'Daily Helpful Limit Per Member', '회원별 하루 도움돼요 한도', 250, 'Y', '120', 'COUNT', 'INTEGER', '10', '10000', 'SYSTEM', 'FLYWAY:V92'),
(103454, 1731, 'REVIEW_POLICY', 'REVIEW_HELPFUL_TOGGLE_LIMIT', '도움돼요 되풀이 한도', 'Helpful Toggle Limit', '도움돼요 되풀이 한도', 260, 'Y', '12', 'COUNT', 'INTEGER', '2', '1000', 'SYSTEM', 'FLYWAY:V92');

-- REVIEW_DETAIL_RATING_ITEM 세부 평가 항목. ATTR1 = 묻는 관리 분류 대분류, ATTR2 = 고를 수 있는 값
INSERT INTO SYS_CODE_GROUP (CODE_GROUP_ID, CODE_GROUP_CD, CODE_GROUP_NM, CODE_GROUP_ENGLISH_NM, OWNER_DOMAIN_CD, ATTR1_NM, ATTR1_TYPE_CD, ATTR2_NM, ATTR2_TYPE_CD, ATTR2_REF_GROUP_CD, ATTR3_NM, ATTR3_TYPE_CD, ATTR3_REF_GROUP_CD, ATTR4_NM, ATTR4_TYPE_CD, ATTR5_NM, ATTR5_TYPE_CD, CODE_GROUP_DESC, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1730, 'REVIEW_DETAIL_RATING_ITEM', '리뷰 세부 평가 항목', 'Review Detail Rating Item', 'PRM', '관리 분류 대분류', 'TEXT', '값 목록', 'TEXT', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '리뷰 세부 평가 항목', 'SYSTEM', 'FLYWAY:V92');
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103395, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'THICKNESS', '두께', 'Thickness', '두께', 10, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'THIN,MEDIUM,THICK', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103396, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'STRETCH', '신축성', 'Stretch', '신축성', 20, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'NONE,SLIGHT,YES', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103397, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'SHEERNESS', '비침', 'Sheerness', '비침', 30, 'N', 'OUTER,TOP,BOTTOM,ONEPIECE,JUMPSUIT', 'NONE,SLIGHT,HIGH', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92'),
(103398, 1730, 'REVIEW_DETAIL_RATING_ITEM', 'WEIGHT_FEEL', '무게감', 'Weight Feel', '무게감', 40, 'N', 'OUTER', 'LIGHT,MEDIUM,HEAVY', NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92');

-- STATUS_HIST_TARGET 상태 이력 대상
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(103649, 1581, 'STATUS_HIST_TARGET', 'PRM_REVIEW', '리뷰', 'Review', '리뷰', 120, 'Y', NULL, NULL, NULL, NULL, NULL, 'SYSTEM', 'FLYWAY:V92');

-- 메뉴와 권한 : 숨기기·신고 처리 = WRITE, 이의 심사·삭제 확정 = APPROVE
INSERT INTO SYS_ADMIN_PERMISSION (ADMIN_PERMISSION_ID, MENU_CD, PERMISSION_ACTION_CD, MENU_NM, MENU_SORT_SN, USE_YN, INTERNET_ISOLATION_REQUIRED_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(110, 'PRM_REVIEW', 'READ', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(111, 'PRM_REVIEW', 'WRITE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92'),
(112, 'PRM_REVIEW', 'APPROVE', '상품평 관리', 270, 'Y', 'N', 'SYSTEM', 'FLYWAY:V92');
-- 역할: 1 최고 관리자 READ·WRITE·APPROVE / 3 MD READ / 7 고객 응대 READ·WRITE / 8 개인정보 보호 담당 READ·APPROVE
INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(1, 110, 'SYSTEM', 'FLYWAY:V92'),
(1, 111, 'SYSTEM', 'FLYWAY:V92'),
(1, 112, 'SYSTEM', 'FLYWAY:V92'),
(3, 110, 'SYSTEM', 'FLYWAY:V92'),
(7, 110, 'SYSTEM', 'FLYWAY:V92'),
(7, 111, 'SYSTEM', 'FLYWAY:V92'),
(8, 110, 'SYSTEM', 'FLYWAY:V92'),
(8, 112, 'SYSTEM', 'FLYWAY:V92');

-- 배치 작업
INSERT INTO SYS_BATCH_JOB (BATCH_JOB_ID, JOB_CD, JOB_NM, JOB_DESC, OWNER_DOMAIN_CD, EXECUTION_MEANS_CD, USE_YN, EXECUTION_LIMIT_MINUTE_CNT, NO_PROGRESS_LIMIT_MINUTE_CNT, SCHEDULE_DESC, EXPECTED_INTERVAL_MINUTE_CNT, ONCE_PER_BASE_DATE_YN, AUTO_RETRY_CNT, PII_PURGE_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(80, 'PRM_REVIEW_AGGREGATE', '리뷰 캐시 집계 (상품 판매 상세 리뷰 캐시 5개)', '리뷰 캐시 집계 (상품 판매 상세 리뷰 캐시 5개)', 'PRM', 'DB_EVENT', 'Y', 5, 3, '10분마다', 10, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(81, 'PRM_REVIEW_PURGE', '리뷰 정리 (작성자 삭제 내용 비움, 사진 파일 삭제)', '리뷰 정리 (작성자 삭제 내용 비움, 사진 파일 삭제)', 'PRM', 'APPLICATION', 'Y', 60, 10, '매일 03:50', 1440, 'Y', 0, 'Y', 'SYSTEM', 'FLYWAY:V92'),
(82, 'PRM_REVIEW_DAILY_CHECK', '리뷰 매일 검증 (포토 여부·신고·도움돼요 수, 세대 묶음 키, SKU 소속)', '리뷰 매일 검증 (포토 여부·신고·도움돼요 수, 세대 묶음 키, SKU 소속)', 'PRM', 'APPLICATION', 'Y', 60, 10, '매일 06:30', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(83, 'PRM_REVIEW_HELPFUL_APPLY', '도움돼요 수 반영 (새로 누르거나 취소한 것을 모아서 셈)', '도움돼요 수 반영 (새로 누르거나 취소한 것을 모아서 셈)', 'PRM', 'APPLICATION', 'Y', 5, 3, '1분마다', 1, 'N', 0, 'N', 'SYSTEM', 'FLYWAY:V92'),
(84, 'PRM_REVIEW_TEMP_MEASURE_MONITOR', '권리침해 임시조치 기한 알림 (7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관, 지난 것은 매일)', '권리침해 임시조치 기한 알림 (7일 전, 3일 전부터 매일, 1일 전 최고 관리자 이관, 지난 것은 매일)', 'PRM', 'APPLICATION', 'Y', 10, 5, '매일 09:15', 1440, 'Y', 0, 'N', 'SYSTEM', 'FLYWAY:V92');

-- 알림 문구 (보류의 경보)
INSERT INTO SYS_NOTIFICATION_TEMPLATE (NOTIFICATION_TEMPLATE_ID, NOTIFICATION_TYPE_CD, NOTIFICATION_CHANNEL_CD, TEMPLATE_VER, TEMPLATE_APPROVAL_STATUS_CD, APPROVED_AT, USE_START_AT, EXTERNAL_VENDOR_ID, VENDOR_TEMPLATE_CD, TITLE_CN, BODY_CN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(110, 'PRM_REVIEW_OBJECTION_RESULT', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'review_objection_result_v1', NULL, '[예시몰] #{상품명} 상품평의 이의제기 결과: #{처리결과}. 사유: #{처리사유}', 'SYSTEM', 'FLYWAY:V92'),
(111, 'PRM_REVIEW_OBJECTION_RESULT', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_review_objection_result_v1', '[예시몰] 이의제기 결과 안내', '[예시몰] #{상품명} 상품평의 이의제기 결과: #{처리결과}. 사유: #{처리사유}', 'SYSTEM', 'FLYWAY:V92'),
(112, 'PRM_REVIEW_RIGHTS_ACTION', 'ALIMTALK', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'review_rights_action_v1', NULL, '[예시몰] #{상품명} 상품평이 권리침해 신고로 #{종료일}까지 임시로 가려졌습니다. 이의가 있으면 그 전에 내 상품평에서 다시 게시를 요청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V92'),
(113, 'PRM_REVIEW_RIGHTS_ACTION', 'LMS', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', 5, 'lms_review_rights_action_v1', '[예시몰] 상품평 임시조치 안내', '[예시몰] #{상품명} 상품평이 권리침해 신고로 #{종료일}까지 임시로 가려졌습니다. 이의가 있으면 그 전에 내 상품평에서 다시 게시를 요청할 수 있습니다.', 'SYSTEM', 'FLYWAY:V92'),
(114, 'PRM_REVIEW_TEMP_MEASURE_EXPIRING', 'EMAIL', 1, 'APPROVED', '2026-09-01 09:00:00', '2026-09-01 09:00:00', NULL, NULL, '[상품평] 판단을 기다리는 임시조치 #{대상건수}건', '<p>기한이 다가오거나 지난 권리침해 임시조치가 #{대상건수}건 있습니다. 가장 이른 종료일은 #{가장이른종료일}입니다. 저절로 공개되거나 지워지지 않으니 상품평 관리에서 판단해 주세요.</p>', 'SYSTEM', 'FLYWAY:V92');
