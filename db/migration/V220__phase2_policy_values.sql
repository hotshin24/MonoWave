-- V220__phase2_policy_values.sql: 2차 기능이 읽는 기준값 28개
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

-- ORDER_POLICY 12개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102343, 1544, 'ORDER_POLICY', 'CART_MEMBER_MAX_ROWS', '회원 장바구니 행 수 상한', 'Member Cart Max Rows', '회원 장바구니 행 수 상한', 30, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V220'),
(102344, 1544, 'ORDER_POLICY', 'CART_GUEST_MAX_ROWS', '비회원 키당 장바구니 행 수 상한', 'Guest Cart Max Rows', '비회원 키당 장바구니 행 수 상한', 40, 'Y', '50', 'COUNT', 'INTEGER', NULL, NULL, 'SYSTEM', 'FLYWAY:V220'),
(102359, 1544, 'ORDER_POLICY', 'GIFT_ADDRESS_INPUT_DAYS', '선물 배송지 입력 기한 일수', 'Gift Address Input Days', '선물 배송지 입력 기한 일수', 210, 'Y', '7', 'DAY', 'INTEGER', '3', '14', 'SYSTEM', 'FLYWAY:V220'),
(102360, 1544, 'ORDER_POLICY', 'GIFT_LINK_MAX_SEND', '선물 링크 최대 발송 횟수', 'Gift Link Max Sends', '선물 링크 최대 발송 횟수', 220, 'Y', '5', 'COUNT', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V220'),
(102361, 1544, 'ORDER_POLICY', 'GIFT_LINK_MIN_INTERVAL', '선물 링크 다시 보내기 최소 간격', 'Gift Link Min Resend Interval', '선물 링크 다시 보내기 최소 간격', 230, 'Y', '10', 'MINUTE', 'INTEGER', '1', '60', 'SYSTEM', 'FLYWAY:V220'),
(102362, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_LOCK_COUNT', '비회원 조회 잠금 실패 횟수', 'Guest Lookup Lock Failure Count', '비회원 조회 잠금 실패 횟수', 240, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102363, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_LOCK_PERIOD', '비회원 조회 잠금 시간', 'Guest Lookup Lock Period', '비회원 조회 잠금 시간', 250, 'Y', '30', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102364, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_FAIL_RESET', '비회원 조회 실패 횟수 초기화 시간', 'Guest Lookup Failure Reset', '비회원 조회 실패 횟수 초기화 시간', 260, 'Y', '1440', 'MINUTE', 'INTEGER', '60', '10080', 'SYSTEM', 'FLYWAY:V220'),
(102365, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_FAIL_LIMIT', 'IP별 조회 실패 허용 횟수', 'Guest Lookup IP Failure Limit', 'IP별 조회 실패 허용 횟수', 270, 'Y', '20', 'COUNT', 'INTEGER', '10', '100', 'SYSTEM', 'FLYWAY:V220'),
(102366, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_WINDOW', 'IP 실패 집계 시간', 'Guest Lookup IP Window', 'IP 실패 집계 시간', 280, 'Y', '60', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102367, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_IP_BLOCK_PERIOD', 'IP 차단 시간', 'Guest Lookup IP Block Period', 'IP 차단 시간', 290, 'Y', '60', 'MINUTE', 'INTEGER', '10', '1440', 'SYSTEM', 'FLYWAY:V220'),
(102368, 1544, 'ORDER_POLICY', 'GUEST_LOOKUP_CAPTCHA_COUNT', '자동 입력 방지 확인 요구 실패 횟수', 'Guest Lookup CAPTCHA Failure Count', '자동 입력 방지 확인 요구 실패 횟수', 300, 'Y', '3', 'COUNT', 'INTEGER', '1', '10', 'SYSTEM', 'FLYWAY:V220');

-- PAYMENT_POLICY 3개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102375, 1545, 'PAYMENT_POLICY', 'ADDITIONAL_PAYMENT_TIMEOUT', '추가 결제 미완료 만료 시간', 'Additional Payment Timeout', '추가 결제 미완료 만료 시간', 50, 'Y', '72', 'HOUR', 'INTEGER', '24', '168', 'SYSTEM', 'FLYWAY:V220'),
(102389, 1545, 'PAYMENT_POLICY', 'PAYOUT_TRANSFER_RETRY_MAX', '예치금 출금 이체 재시도 횟수', 'Deposit Withdrawal Transfer Retry Max', '예치금 출금 이체 재시도 횟수', 210, 'Y', '3', 'COUNT', 'INTEGER', '0', '5', 'SYSTEM', 'FLYWAY:V220'),
(102397, 1545, 'PAYMENT_POLICY', 'RECON_UNRESOLVED_ALERT_DAYS', '미해결 불일치 알림 일수', 'Unresolved Mismatch Alert Days', '미해결 불일치 알림 일수', 290, 'Y', '3', 'DAY', 'INTEGER', '1', '14', 'SYSTEM', 'FLYWAY:V220');

-- DELIVERY_POLICY 1개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102408, 1546, 'DELIVERY_POLICY', 'WAYBILL_LOCK_WAIT_SECONDS', '송장번호 이름 잠금 대기 시간', 'Waybill Number Named Lock Wait', '송장번호 이름 잠금 대기 시간', 100, 'Y', '5', 'SECOND', 'INTEGER', '1', '30', 'SYSTEM', 'FLYWAY:V220');

-- STOCK_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102416, 1547, 'STOCK_POLICY', 'STALE_HOLD_DAYS', '오래된 보류 일수', 'Stale Hold Days', '오래된 보류 일수', 80, 'Y', '30', 'DAY', 'INTEGER', '7', '180', 'SYSTEM', 'FLYWAY:V220'),
(102420, 1547, 'STOCK_POLICY', 'INBOUND_MOVE_CONSENT_DUE', '입고 차수 이동 동의 응답 기한', 'Inbound Plan Move Consent Due', '입고 차수 이동 동의 응답 기한', 120, 'Y', '3', 'DAY', 'INTEGER', '1', '14', 'SYSTEM', 'FLYWAY:V220');

-- MEMBER_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(100520, 1055, 'MEMBER_POLICY', 'RETURN_ABUSE_RATE', '반품 남용 검토 반품률', 'Return Abuse Review Rate', '반품 남용 검토 반품률', 80, 'Y', '50', 'PERCENT', 'DECIMAL', '20', '100', 'SYSTEM', 'FLYWAY:V220'),
(102982, 1055, 'MEMBER_POLICY', 'UNSUBSCRIBE_LINK_VALID_PERIOD', '수신거부 링크 유효 기간', 'Unsubscribe Link Valid Period', '수신거부 링크 유효 기간', 210, 'Y', '90', 'DAY', 'INTEGER', '30', '365', 'SYSTEM', 'FLYWAY:V220');

-- SYSTEM_POLICY 6개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102648, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_REFUND_ACCOUNT_ONE_WON', '인증번호 유효 시간 (환불 계좌 1원 인증)', 'Verification Expiry (Refund Account One-Won)', '인증번호 유효 시간 (환불 계좌 1원 인증)', 20, 'Y', '10', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102649, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_GIFT_RECIPIENT', '인증번호 유효 시간 (선물 받는 사람 확인)', 'Verification Expiry (Gift Recipient)', '인증번호 유효 시간 (선물 받는 사람 확인)', 30, 'Y', '5', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102651, 1602, 'SYSTEM_POLICY', 'VERIFICATION_VALID_PERIOD_GUEST_ORDER_PASSWORD_RESET', '인증번호 유효 시간 (비회원 조회 비밀번호 재설정)', 'Verification Expiry (Guest Order Password Reset)', '인증번호 유효 시간 (비회원 조회 비밀번호 재설정)', 50, 'Y', '5', 'MINUTE', 'INTEGER', '3', '30', 'SYSTEM', 'FLYWAY:V220'),
(102653, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_REFUND_ACCOUNT_ONE_WON', '인증 시도 한도 (환불 계좌 1원 인증)', 'Verification Attempt Limit (Refund Account One-Won)', '인증 시도 한도 (환불 계좌 1원 인증)', 70, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102654, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_GIFT_RECIPIENT', '인증 시도 한도 (선물 받는 사람 확인)', 'Verification Attempt Limit (Gift Recipient)', '인증 시도 한도 (선물 받는 사람 확인)', 80, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220'),
(102656, 1602, 'SYSTEM_POLICY', 'VERIFICATION_ATTEMPT_LIMIT_GUEST_ORDER_PASSWORD_RESET', '인증 시도 한도 (비회원 조회 비밀번호 재설정)', 'Verification Attempt Limit (Guest Order Password Reset)', '인증 시도 한도 (비회원 조회 비밀번호 재설정)', 100, 'Y', '5', 'COUNT', 'INTEGER', '3', '10', 'SYSTEM', 'FLYWAY:V220');

-- CLAIM_POLICY 2개
INSERT INTO SYS_CODE (CODE_ID, CODE_GROUP_ID, CODE_GROUP_CD, CODE_CD, CODE_NM, CODE_ENGLISH_NM, CODE_DESC, SORT_SN, ADMIN_VALUE_EDIT_YN, ATTR1_VAL, ATTR2_VAL, ATTR3_VAL, ATTR4_VAL, ATTR5_VAL, CREATED_BY_TYPE_CD, CREATED_BY) VALUES
(102938, 1680, 'CLAIM_POLICY', 'CLAIM_APPROVAL_DUE_BUSINESS_DAYS', '관리자 승인 처리 기한 (영업일)', 'Claim Approval Due Business Days', '관리자 승인 처리 기한 (영업일)', 50, 'Y', '2', 'DAY', 'INTEGER', '1', '5', 'SYSTEM', 'FLYWAY:V220'),
(102940, 1680, 'CLAIM_POLICY', 'CLAIM_PAYMENT_WAIT_LIMIT_DAYS', '추가 결제 대기 기한', 'Claim Payment Wait Limit Days', '추가 결제 대기 기한', 70, 'Y', '3', 'DAY', 'INTEGER', '1', '7', 'SYSTEM', 'FLYWAY:V220');
