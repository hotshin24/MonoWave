package com.shop.security;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.web.PiiQuery;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.mysql.MySQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * 보안 P2 : 접속 기록을 남기지 못하면 개인정보를 주지 않는다. 주소를 손으로 고르지 않고 {@link PiiQuery}가 붙은 조회, 가림 해제, 내려받기를
 * 모두 찾아 부른다. 실패는 앱의 부품이 아니라 DB에서 낸다: 접속 기록 표에 넣는 것을 거절하는 트리거를 잠시 둔다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PiiLogFailureSweepTest.Clocks.class})
class PiiLogFailureSweepTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026", PHONE = "01086925803", EMAIL = "s23.sweep@example.com", DETAIL = "923동 2323호";

    /** 이 시험이 반드시 실제로 확인해야 하는 주소. 자료가 없어 건너뛴 것이 통과로 보이지 않게 한다 */
    static final List<String> MUST = List.of("GET /api/admin/orders", "GET /api/admin/orders/{orderNo}", "POST /api/admin/orders/{orderNo}/unmask", "GET /api/admin/members",
            "GET /api/admin/members/{memberNo}", "POST /api/admin/members/{memberNo}/unmask", "GET /api/admin/shipments", "GET /api/admin/shipments/{shipmentRequestId}",
            "POST /api/admin/shipments/{shipmentRequestId}/unmask", "GET /api/admin/payments", "GET /api/admin/payments/{paymentNo}", "GET /api/admin/refund-requests",
            "GET /api/admin/admin-users", "GET /api/admin/pii-access-logs", "POST /api/admin/members/download", "POST /api/admin/orders/download");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        Clock fixedClock() { return Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;
    @Autowired MySQLContainer mysql;
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;

    private Cookie session, csrf;

    private record Call(HttpMethod method, String url, String body) {}

    @Test
    @DisplayName("접속 기록 표가 넣기를 거절하면 개인정보 조회·가림 해제·내려받기가 모두 500이고 원문도 파일도 나가지 않는다. 고치면 다시 된다")
    void noRecordNoData() throws Exception {
        prepare();
        Map<String, Call> calls = new TreeMap<>();
        List<String> skipped = new ArrayList<>();
        requestMappingHandlerMapping.getHandlerMethods().forEach((info, handler) -> {
            PiiQuery q = handler.getMethodAnnotation(PiiQuery.class);
            if (q == null) return;
            for (String pattern : info.getPatternValues()) for (var m : info.getMethodsCondition().getMethods()) {
                String name = m + " " + pattern;
                boolean read = m.name().equals("GET") || pattern.endsWith("/unmask") || pattern.endsWith("/download");
                String url = read ? url(pattern) : null;
                if (url == null) skipped.add(name + (read ? " (자료 없음)" : " (바꾸는 일)"));
                else calls.put(name, new Call(m.asHttpMethod(), url, body(pattern)));
            }
        });

        Map<String, Call> works = new TreeMap<>();
        for (var e : calls.entrySet()) {
            MockHttpServletResponse r = send(e.getValue());
            if (r.getStatus() == 200) works.put(e.getKey(), e.getValue());
            else skipped.add(e.getKey() + " (정상일 때 " + r.getStatus() + " " + cut(r) + ")");
        }
        System.out.println("[P2] 확인한 주소 " + works.size() + ": " + works.keySet() + "\n[P2] 확인하지 못한 주소: " + skipped);
        assertThat(works.keySet()).as("정상일 때 200이어야 하는 주소").containsAll(MUST);
        // 정상 대조: 가림 해제는 정말 원문을 준다
        assertThat(text(send(works.get("POST /api/admin/orders/{orderNo}/unmask")))).contains(PHONE);

        long before = logs();
        root("CREATE TRIGGER S23_NO_LOG BEFORE INSERT ON SYS_PII_ACCESS_LOG FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 's23'");
        List<String> leaked = new ArrayList<>();
        try {
            for (var e : works.entrySet()) {
                MockHttpServletResponse r = send(e.getValue());
                String t = text(r);
                if (r.getStatus() != 500 || !t.contains("ACCESS_LOG_FAILED") || r.getHeader("Content-Disposition") != null || t.contains(PHONE) || t.contains(EMAIL) || t.contains(DETAIL))
                    leaked.add(e.getKey() + " → " + r.getStatus() + " " + (t.length() > 120 ? t.substring(0, 120) : t));
            }
        } finally {
            root("DROP TRIGGER S23_NO_LOG");
        }
        assertThat(leaked).as("기록이 없는데 응답한 주소").isEmpty();
        assertThat(logs()).isEqualTo(before);
        for (var e : works.entrySet()) assertThat(send(e.getValue()).getStatus()).as("고친 뒤 " + e.getKey()).isEqualTo(200);
        assertThat(logs()).isGreaterThanOrEqualTo(before + works.size());
    }

    private long logs() { return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG", Long.class); }

    /** 이 클래스만 쓰는 DB라 되돌리지 않는다 */
    private void prepare() throws Exception {
        String v = hasher.currentVersion();
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET RECIPIENT_MOBILE_PHONE_NUMBER_ENC = ?, RECIPIENT_MOBILE_PHONE_NUMBER_HASH = ?, DETAIL_ADDRESS_ENC = ?, ENTRANCE_ACCESS_ENC = NULL, DELIVERY_REQUEST_ENC = NULL",
                cipher.encrypt(PHONE), hasher.hmac(v, PHONE), cipher.encrypt(DETAIL));
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, EMAIL_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ? WHERE MEMBER_ID = 1",
                cipher.encrypt(EMAIL), hasher.hmac(v, EMAIL), cipher.encrypt(PHONE), hasher.hmac(v, PHONE));
        // 나머지 회원의 테스트 데이터 암호문은 표시용이라 풀리지 않는다. 목록과 내려받기는 여러 회원을 함께 읽으므로 모두 진짜 암호문으로
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID <> 1", cipher.encrypt("other@example.com"), cipher.encrypt("01055500000"));
        for (String t : List.of("DLV_PICKUP_REQUEST", "DLV_PICKUP"))
            jdbc.update("UPDATE " + t + " SET SENDER_MOBILE_PHONE_NUMBER_ENC = ?, DETAIL_ADDRESS_ENC = ?, PICKUP_REQUEST_ENC = NULL WHERE SENDER_MOBILE_PHONE_NUMBER_ENC IS NOT NULL", cipher.encrypt(PHONE), cipher.encrypt(DETAIL));
        jdbc.update("UPDATE DLV_SHIPMENT SET RECIPIENT_MOBILE_PHONE_NUMBER_ENC = ?, DETAIL_ADDRESS_ENC = ?, DELIVERY_REQUEST_ENC = NULL", cipher.encrypt(PHONE), cipher.encrypt(DETAIL));
        jdbc.update("UPDATE SYS_ADMIN_USER SET MOBILE_PHONE_NUMBER_ENC = ? WHERE MOBILE_PHONE_NUMBER_ENC IS NOT NULL", cipher.encrypt("01090000099"));
        jdbc.update("UPDATE SYS_ADMIN_USER SET EMAIL_ENC = ? WHERE EMAIL_ENC IS NOT NULL", cipher.encrypt("admin@example.com"));
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 1", passwords.encode(PW), cipher.encrypt("01090000001"));
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"admin.root\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(text(r.getResponse())).isEqualTo(200);
        session = r.getResponse().getCookie("SHOP_ADMIN_SESSION");
        csrf = r.getResponse().getCookie("SHOP_ADMIN_CSRF");
        assertThat(send(new Call(HttpMethod.POST, "/api/admin/auth/mfa", "{\"code\": \"" + sms.lastCode("01090000001") + "\"}")).getStatus()).isEqualTo(204);
    }

    private MockHttpServletResponse send(Call c) throws Exception {
        MockHttpServletRequestBuilder b = request(c.method(), c.url()).cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()).header("X-Access-Reason", "DATA_SUBJECT_REQUEST")
                .header("X-Access-Reason-Desc", "%EB%B3%B4%EC%95%88%20%EC%8B%9C%ED%97%98%20%ED%99%95%EC%9D%B8%EC%9A%A9%20%EC%A1%B0%ED%9A%8C");
        if (c.body() != null) b.contentType(MediaType.APPLICATION_JSON).content(c.body());
        return mvc.perform(b).andReturn().getResponse();
    }

    private static String text(MockHttpServletResponse r) { return new String(r.getContentAsByteArray(), StandardCharsets.UTF_8); }

    private static String cut(MockHttpServletResponse r) { String t = text(r); return t.length() > 160 ? t.substring(0, 160) : t; }

    /** 자료가 있는 첫 행으로 주소를 채운다. 없으면 null */
    private String url(String pattern) {
        String list = switch (pattern) {
            case "/api/admin/orders", "/api/admin/shipments", "/api/admin/payments", "/api/admin/refund-requests" -> "?from=2026-11-01&to=2026-11-30";
            case "/api/admin/members" -> "?from=2025-12-06&to=2026-12-06";
            case "/api/admin/member-coupons", "/api/admin/notification-sends" -> "?memberNo=" + first("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1");
            default -> "";
        };
        if (!pattern.contains("{")) return pattern + list;
        String sql = switch (pattern.replaceAll("/(unmask|contacts/unmask|applicant/unmask|history|subjects)$", "")) {
            case "/api/admin/orders/{orderNo}" -> "SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = 1";
            case "/api/admin/members/{memberNo}" -> "SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1";
            case "/api/admin/shipments/{shipmentRequestId}" -> "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST ORDER BY 1 LIMIT 1";
            case "/api/admin/payments/{paymentNo}" -> "SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = 1 LIMIT 1";
            case "/api/admin/refund-requests/{refundRequestId}" -> "SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST ORDER BY 1 LIMIT 1";
            case "/api/admin/reviews/{id}" -> "SELECT REVIEW_ID FROM PRM_REVIEW ORDER BY 1 LIMIT 1";
            case "/api/admin/inquiries/{id}" -> "SELECT INQUIRY_ID FROM CLM_INQUIRY ORDER BY 1 LIMIT 1";
            case "/api/admin/product-questions/{id}" -> "SELECT PRODUCT_QNA_ID FROM CLM_PRODUCT_QNA ORDER BY 1 LIMIT 1";
            case "/api/admin/pickup-requests/{id}" -> "SELECT PICKUP_REQUEST_ID FROM DLV_PICKUP_REQUEST ORDER BY 1 LIMIT 1";
            case "/api/admin/member-coupons/{id}" -> "SELECT MEMBER_COUPON_ID FROM PRM_MEMBER_COUPON ORDER BY 1 LIMIT 1";
            case "/api/admin/notification-sends/{id}" -> "SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID IS NOT NULL ORDER BY 1 LIMIT 1";
            case "/api/admin/admin-users/{adminUserId}" -> "SELECT 7";
            case "/api/admin/pii-access-logs/{id}" -> "SELECT PII_ACCESS_LOG_ID FROM SYS_PII_ACCESS_LOG ORDER BY 1 LIMIT 1";
            case "/api/admin/admin-action-logs/{id}" -> "SELECT ADMIN_ACTION_LOG_ID FROM SYS_ADMIN_ACTION_LOG ORDER BY 1 LIMIT 1";
            case "/api/admin/data-change-logs/{id}" -> "SELECT DATA_CHANGE_LOG_ID FROM SYS_DATA_CHANGE_LOG ORDER BY 1 LIMIT 1";
            case "/api/admin/suppliers/{id}" -> "SELECT EXTERNAL_VENDOR_ID FROM SCM_SUPPLIER ORDER BY 1 LIMIT 1";
            default -> null;
        };
        String id = sql == null ? null : first(sql);
        String done = id == null ? null : pattern.replaceFirst("\\{[^}]+}", id);
        return done == null || done.contains("{") ? null : done;
    }

    private String first(String sql) {
        try {
            List<String> r = jdbc.queryForList(sql, String.class);
            return r.isEmpty() ? null : r.getFirst();
        } catch (org.springframework.dao.DataAccessException e) {
            return null;   // 이름이 다른 표는 "자료 없음"으로 목록에 남는다
        }
    }

    private static String body(String pattern) {
        String range = "\"from\": \"2025-12-06\", \"to\": \"2026-12-06\", ";
        if (pattern.endsWith("/members/download")) return "{" + range + "\"groups\": [\"NAME\", \"EMAIL\"], \"filePassword\": \"S23!File#2026\"}";
        if (pattern.endsWith("/orders/download")) return "{\"from\": \"2026-11-01\", \"to\": \"2026-11-30\", \"groups\": [\"RECIPIENT_CONTACT\"], \"filePassword\": \"S23!File#2026\"}";
        if (pattern.contains("/members/") && pattern.endsWith("/unmask")) return "{\"groups\": [\"CONTACT\"]}";
        if (pattern.contains("/payments/") && pattern.endsWith("/unmask")) return "{\"groups\": [\"DEPOSITOR\", \"MOBILE_PHONE\", \"REFUND_ACCOUNT\"]}";
        if (pattern.contains("/pickup-requests/")) return "{\"groups\": [\"SENDER_CONTACT\"]}";
        if (pattern.endsWith("/unmask")) return "{\"groups\": [\"RECIPIENT_CONTACT\"]}";
        return null;
    }

    private void root(String sql) throws Exception {
        try (var c = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword()); var s = c.createStatement()) { s.execute(sql); }
    }
}
