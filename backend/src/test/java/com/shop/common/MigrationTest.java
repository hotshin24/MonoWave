package com.shop.common;

import com.shop.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** db/migration V1~V15(V3 배치, V4 시스템 인증번호, 접속 기록, V13 기준 데이터 시드)이 Flyway로 적용되고 서버 설정이 공통 결정과 같은지. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MigrationTest {

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("마이그레이션 26개가 모두 적용되고 시드 행이 들어간다")
    void appliesAllMigrations() {
        assertThat(flyway.info().applied()).hasSize(247);   // C33-036: 현재 V*.sql 247개(후보 cfcdb996e는 246개, 이후 V341 추가), 기존 235개 기준을 실제 파일 수에 맞춤.   // 상품평 V90~V94. 배송 사고 기준 행 V57, 회수 목표일 설명 V58. 할인·쿠폰·제재 V60~V67. 소셜 재시도 1시간마다 V35. 배송 2차 V50~V53, 10년 삭제 V55.  V34 정리 작업 2개가 한 테이블이 실패해도 계속함.  V33 AI 기록 30일 뒤 회원 연결 끊기.  V32 배송 제한 지역 우편번호.  V29~V31 AI 공통코드·시드·보관 정리.  V28 AI 공통 테이블 5개.  V27 클레임 공통코드 시드 (2026-12-20 차수-20, 클레임).   // V26 1차 정리 작업 6개, V18~V25 공통코드 시드, V17 주문 정리, V14 배치 이벤트 프로시저, V15 통계·상품 판매 일 집계 프로시저, V16 비주문 출고 정리
        assertThat(flyway.info().pending()).isEmpty();
        // 하루에 여러 번 도는 작업이 "기준 일자당 한 번만"이면 첫 실행 말고는 모두 건너뛴다. 하루 한 번 이하인 작업은 반대로 켜져 있어야 한다
        assertThat(jdbc.queryForList("SELECT JOB_CD FROM SYS_BATCH_JOB WHERE (ONCE_PER_BASE_DATE_YN = 'Y') <> (COALESCE(EXPECTED_INTERVAL_MINUTE_CNT, 0) >= 1440)", String.class)).isEmpty();
        Integer tables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME <> 'flyway_schema_history'", Integer.class);
        Integer fks = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()", Integer.class);
        assertThat(tables).isEqualTo(266);   // V330 MBR_EMPLOYEE_ELIGIBILITY_TERMINATION 추가: db/migration의 CREATE TABLE 266개.   // 상품평 6개 (V90). 할인·쿠폰·제재 14개 (V61~V64). 배송 2차 13개 (V50).   // AI 공통 테이블 5개.  2026-12-20 클레임 4개 1차 (고객 반품 신청, 차수-20).  2026-12-20 배송지 주소록 (회원).  2026-12-19 1차로 올린 4개: 분리 보관, 저장 결제수단, 현금영수증·결제 부가 정보, 다운로드 대상 상세, 회원 등급 변경 이력, 외부 업체·영업일 달력, 주문 처리 기록 (주문), 재사용 금지 값, 데이터 변경 로그, 알림 2개, 통계 2개, 관리자 작업 로그, 가입 유입 경로, 시스템 3개 (상태 이력), 상품 판매 일 집계
        assertThat(fks).isEqualTo(885);   // 상품평 (V90). 할인·쿠폰·제재 (V61~V64). 배송 2차 (V50).   // AI FK 12개.  클레임 FK 20개, 결제 → 클레임 2개 (2026-12-20).  배송지 → 회원, 회원 상세 기본 배송지 → 배송지 복합,  분리 보관 → 회원, 저장 결제수단 → 회원, 현금영수증 4개 (결제, 결제 취소, 자기 참조 2), 결제 부가 정보 2개 (결제, 주문 변경 이력), 등급 변경 이력 3개 (회원, 이전, 새 등급), 공통코드 값 → 그룹 복합 FK, 외부 업체 4개 (알림 템플릿, 발송, 운송장 → 업체, 업체 → 담당 관리자), 주문 처리 기록 5개 (주문, 주문 상품 복합, 상태 이력 자동 확정 근거, 환불 요청 단일, 복합), 알림 7개 (템플릿, 발송 → 템플릿 복합, 대체 자기, 회원, 주문), 가입 유입 경로 → 회원, 판매 일 집계 → 컬러 복합 FK (때 대응), 통합 뒤 넘김 정리 관리자 FK 10개, 표시 내용 이력 → 상태 이력, 판매 일 집계 → 컬러
        // 시드 : 회원 등급 5, 창고 2, 관리 분류 88, 배치 작업 49
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_GRADE", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForList("SELECT WAREHOUSE_CD FROM SCM_WAREHOUSE ORDER BY WAREHOUSE_ID", String.class)).containsExactly("ICH01", "BSN01");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_CATEGORY", Integer.class)).isEqualTo(88);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_COLOR WHERE COLOR_CD = 'NONE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_EXTERNAL_VENDOR", Integer.class)).isEqualTo(6);   // 1차 업체
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE_GROUP", Integer.class)).isEqualTo(675);   // 상품평 +17 (V91·V92). 할인 정책값 그룹 +1 (V67). 할인·쿠폰·제재 +41 (V66). 배송 2차 +33 (V51).   // 배송 제한 지역 우편번호 +1 (V32).  AI 그룹 +17 (V29).  클레임 그룹 +19 (V27, 2026-12-20).  분리 보관 사유, 저장 결제수단 상태, 현금영수증·결제대금예치·FDS·추가 결제 사유 그룹 +10 (2026-12-19 1차 테이블 4개), 등급 변경 사유 그룹, 공통코드 시드 V18~V25
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE", Integer.class)).isEqualTo(3954);   // 상품평 +92 (V91·V92). 배송 사고 +17 (V57). 할인 정책값 +4, 이력·변경 기록 대상 +9 (V67). 할인·쿠폰·제재 +210 (V66). 배송 2차 정책값 +4 (V52). 배송 2차 +161 (V51).   // 배송 제한 지역 우편번호 +2 (V32).  AI 에이전트 이름 +5 (V29).  AI 값 +89 (V29).  명명 표준화  시드 누락 값 +3 (직권 탈퇴 사유 101041·101042·101052). 클레임 값 +93 (V27, 2026-12-20).  회원당 배송지 최대 개수 정책값 1차,  IP별 결제 실패 허용 횟수 정책값 +1, 결제대금예치 배송 등록 재시도 횟수·간격 정책값 +2 (결제), 위 그룹의 값, 업무 참조 유형 출고 요청, 재판매 의심 보류 알림, 출고 취소 안내, UTM 조회 최대 기간 정책값 1차, 등급 변경 사유 5, 알림 종류 ORD_SUPPLY_DEADLINE_ALERT
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_CODE_GROUP_COLUMN", Integer.class)).isEqualTo(1461);   // 상품평 +35 (V91). 할인·쿠폰·제재 +83 (V66). 배송 2차 +93 (V51).   // AI 컬럼 +31 (V29).  클레임 코드 컬럼 +34 (V27, 2026-12-20).  배송지 주소록 코드 컬럼 5,  새 1차 테이블 4개의 코드 컬럼, 다운로드 대상 상세의 정보주체 유형 +1, 상태 이력과 이름만 같은 로그 2칸 뺌, 다운로드 대상 상세 2, 등급 변경 이력 3, SKU 사이즈는 체계마다 그룹이 달라 뺌
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BUSINESS_CALENDAR", Integer.class)).isEqualTo(1461);   // 2024~2027
        // 배치 작업 47행 = 1차 작업 목록 (상품 보관 정리, 재고 보관 정리, 회원 수동 등급 만료, 재고 등급 기준 적용, 배치, 로 주문 정리 2개를 더하고 2차 테이블에 기대는 작업을 뺌), 처음 모양
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE USE_YN = 'Y' AND LOCK_EXPIRES_AT IS NULL AND (UPDATED_AT IS NULL OR JOB_CD = 'MBR_SOCIAL_TOKEN_REVOKE')", Integer.class)).isEqualTo(89);   // 소셜 재시도는 V35가 고침.    // AI 보관 정리 (V31),  회원 보관 정리, 재판매 의심 보류 알림, 소셜 연결 폐기 재시도
        // 관리자 역할 8, 권한 58 = 1차 메뉴 22개의 권한 54행 + 늦은 권한 4(재고 조정 승인, 상품 마스터 승인, 알림 템플릿 승인, 주문 쓰기),
        // 역할별 권한 118 = 설계 ROLES + 늦은 권한 연결
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE", Integer.class)).isEqualTo(13);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_PERMISSION", Integer.class)).isEqualTo(159);   // 상품평 관리 메뉴 3 (V92). AI 사용량 메뉴 (V30),  개인정보 유출 대응 메뉴 3, 고객 요청 처리 메뉴 2, PG 설정 메뉴 2
        assertThat(jdbc.queryForList("SELECT CONCAT(MENU_CD, ':', PERMISSION_ACTION_CD) FROM SYS_ADMIN_PERMISSION", String.class))
                .contains("DLV_SHIPMENT:WRITE", "PRD_PRICE_CHANGE:READ", "PRD_PRICE_CHANGE:APPROVE", "SYS_ADMIN_USER:READ", "INV_STOCK:WRITE", "INV_STOCK:APPROVE",
                        "ORD_ORDER:PII_UNMASK", "MBR_MEMBER:READ", "SYS_STAT_SALES:EXPORT", "SYS_NOTIFICATION:WRITE", "SYS_BATCH:READ")
                .doesNotContain("SHIPMENT:WRITE", "STOCK_ADJUST:WRITE", "STOCK:READ", "ADMIN_USER:READ");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE_PERMISSION", Integer.class)).isEqualTo(320);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p ON p.ADMIN_PERMISSION_ID = rp.ADMIN_PERMISSION_ID"
                + " WHERE p.MENU_CD = 'INV_STOCK' AND p.PERMISSION_ACTION_CD = 'APPROVE'", Integer.class)).isEqualTo(1);
        // 알림 템플릿 13 (주문 법정 통지 3종 × 3채널, 최종 실패 알림, 인증번호 문자, 이메일, 배치 감시 알림)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_TEMPLATE", Integer.class)).isEqualTo(74);   // 상품평 알림 5행 (V92). 개인정보 유출 통지 3행, 배송 지연 안내 2행, 재판매 의심 보류 알림 1행, 출고 취소 안내 2행, 공급 기한 감시 1행, 광고 수신 처리 결과 통지 3행, 배송·결제 고객 안내 6행, 결제 감시 1행, 비밀번호 재설정 링크 1행, 환불 완료 안내 2행
    }

    @Test
    @DisplayName("서버와 연결 설정이 공통 결정과 같다")
    void serverAndConnectionSettingsMatchDecisions() {
        var r = jdbc.queryForMap("SELECT @@time_zone tz, @@character_set_server cs, @@collation_server co, @@lower_case_table_names lc, @@character_set_connection cc");
        assertThat(r.get("tz")).isEqualTo("+09:00");
        assertThat(r.get("cs")).isEqualTo("utf8mb4");
        assertThat(r.get("co")).isEqualTo("utf8mb4_0900_ai_ci");
        assertThat(String.valueOf(r.get("lc"))).isEqualTo("0");
        assertThat(r.get("cc")).isEqualTo("utf8mb4");
        // 앱 연결의 기본 격리 수준
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class)).isEqualTo("READ-COMMITTED");
    }
}
