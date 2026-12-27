package com.shop.warehouse;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.warehouse.service.WarehouseSetupService;
import com.shop.warehouse.service.WarehouseSetupService.LocationInput;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 로케이션의 선반 규칙: 혼적, 적치 한도, 피킹 순번 (4차). 이천(1)의 쓰지 않는 구역 코드 Y1을 쓴다. 커밋되므로 끝나면 이번 행을 지운다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, com.shop.EvidencePdfTestConfiguration.class})
class LocationShelfRuleTest {

    static final String PW = "Shop!Pass2026";
    static final long ICH = 1;
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired JdbcTemplate jdbc;
    @Autowired WarehouseSetupService setup;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired FakeNotificationVendorClient sms;

    long maxLocation, maxShelf, maxLot, maxSession, maxCode, maxSend, maxAccess, maxAction, maxRole;
    List<Map<String, Object>> admins;

    @BeforeEach
    void save() {
        maxLocation = max("WAREHOUSE_LOCATION_ID", "SCM_WAREHOUSE_LOCATION");
        maxShelf = max("LOCATION_STOCK_ID", "SCM_LOCATION_STOCK");
        maxLot = max("STOCK_LOT_ID", "SCM_STOCK_LOT");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxRole = max("ADMIN_USER_ROLE_ID", "SYS_ADMIN_USER_ROLE");
        admins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SCM_LOCATION_STOCK WHERE LOCATION_STOCK_ID > ?", maxShelf);
        jdbc.update("DELETE FROM SCM_STOCK_LOT WHERE STOCK_LOT_ID > ?", maxLot);
        jdbc.update("DELETE FROM SCM_WAREHOUSE_LOCATION WHERE WAREHOUSE_LOCATION_ID > ?", maxLocation);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxRole);
        for (Map<String, Object> a : admins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("LAST_LOGIN_AT"), a.get("UPDATED_BY_TYPE_CD"), a.get("UPDATED_BY"), a.get("UPDATED_AT"), a.get("ADMIN_USER_ID"));
    }

    @Test
    @DisplayName("혼적 규칙과 적치 한도는 지금 놓인 것보다 좁게 바꿀 수 없다. 비운 선반이면 바뀐다")
    void shelfRule() {
        long l = location("Y1", "STORAGE_PICKING");
        shelf(l, 1, 5);
        shelf(l, 4, 3);   // 다른 스타일의 SKU
        refused(() -> { setup.changeShelfRule(l, "SINGLE_ITEM", null, null, null); return null; }, ErrorCode.LOCATION_IN_USE);
        refused(() -> { setup.changeShelfRule(l, "SAME_STYLE", null, null, null); return null; }, ErrorCode.LOCATION_IN_USE);
        refused(() -> { setup.changeShelfRule(l, "FREE", 7, null, null); return null; }, ErrorCode.LOCATION_IN_USE);
        refused(() -> { setup.changeShelfRule(l, "FREE", 0, null, null); return null; }, ErrorCode.LOCATION_INPUT_INVALID);
        refused(() -> { setup.changeShelfRule(l, null, null, null, null); return null; }, ErrorCode.LOCATION_INPUT_INVALID);
        run(() -> { setup.changeShelfRule(l, "FREE", 8, 15, null); return null; });
        assertThat(setup.location(l)).containsEntry("mixedItemRuleCd", "FREE").containsEntry("capacityQty", 8).containsEntry("pickSequenceSn", 15).containsEntry("useYn", "Y");
        refused(() -> { setup.changeShelfRule(l, "FREE", 9, null, null); return null; }, ErrorCode.MASTER_CHANGED);
        jdbc.update("UPDATE SCM_LOCATION_STOCK SET ON_HAND_QTY = 0, EMPTIED_AT = LAST_MOVED_AT WHERE WAREHOUSE_LOCATION_ID = ?", l);
        run(() -> { setup.changeShelfRule(l, "SINGLE_ITEM", 1, null, updatedAt(l)); return null; });
        assertThat(setup.location(l)).containsEntry("mixedItemRuleCd", "SINGLE_ITEM").containsEntry("capacityQty", 1);
    }

    @Test
    @DisplayName("HTTP: 담당 창고 밖은 403, 로그인이 없으면 401, 끝난 일마다 작업 로그 1행")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{21, 22}) jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        Login ich = login("wh.ich", 21), bsn = login("wh.bsn", 22);
        long l = location("Y1", "STORAGE_PICKING");
        String url = "/api/admin/locations/" + l + "/shelf-rule";
        ok(put(url).cookie(ich.csrf()).header("X-CSRF-Token", ich.csrf().getValue()), "{\"mixedItemRuleCd\": \"FREE\"}", 401);   // CSRF 값은 맞고 로그인만 없음
        ok(bsn.with(put(url)), "{\"mixedItemRuleCd\": \"FREE\"}", 403);
        assertThat(ok(ich.with(put(url)), "{\"mixedItemRuleCd\": \"SAME_STYLE\", \"capacityQty\": 30}", 200).get("capacityQty")).isEqualTo(30);
        ok(ich.with(put(url)), "{\"mixedItemRuleCd\": \"FREE\"}", 409);   // 본 뒤에 바뀜
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'SCM_WAREHOUSE_LOCATION'", Integer.class, maxAction)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 도우미

    private long location(String zone, String usage) { return run(() -> setup.addLocation(ICH, new LocationInput(zone, "01", "01", null, usage))); }

    private java.time.LocalDateTime updatedAt(long locationId) { return (java.time.LocalDateTime) setup.location(locationId).get("updatedAt"); }

    /** 로트 하나와 선반 재고 한 줄 */
    private void shelf(long locationId, long skuId, int qty) {
        String no = "LT991231-%04d".formatted(++lotSn);
        long plan = jdbc.queryForObject("SELECT MIN(INBOUND_PLAN_ID) FROM INV_INBOUND_PLAN", Long.class);
        jdbc.update("INSERT INTO SCM_STOCK_LOT (STOCK_LOT_NO, SKU_ID, UNKNOWN_LOT_YN, INBOUND_PLAN_ID, MANUFACTURED_YM, FIRST_RECEIVED_AT, SHIPMENT_STOP_YN, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'N', ?, ?, '2026-12-01', 'N', 'SYSTEM', 'test')", no, skuId, plan, "2099%02d".formatted(lotSn));
        jdbc.update("INSERT INTO SCM_LOCATION_STOCK (WAREHOUSE_LOCATION_ID, STOCK_LOT_ID, SKU_ID, ON_HAND_QTY, FIRST_STOCKED_AT, LAST_MOVED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, STOCK_LOT_ID, SKU_ID, ?, '2026-12-01', '2026-12-01', 'SYSTEM', 'test' FROM SCM_STOCK_LOT WHERE STOCK_LOT_NO = ?", locationId, qty, no);
    }

    private int lotSn;

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private static <T> T run(java.util.function.Supplier<T> s) { return ActorContext.callAs(Actor.admin(21L), s::get); }

    private void refused(java.util.function.Supplier<?> s, ErrorCode code) {
        assertThatThrownBy(() -> run(s)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    record Login(Cookie session, Cookie csrf) {
        <T extends AbstractMockHttpServletRequestBuilder<T>> T with(T b) { return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()); }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MockHttpServletResponse r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getCookie("SHOP_ADMIN_SESSION"), r.getCookie("SHOP_ADMIN_CSRF"));
        ok(l.with(post("/api/admin/auth/mfa")), "{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}", 204);
        return l;
    }

    private Map<?, ?> ok(AbstractMockHttpServletRequestBuilder<?> b, String body, int status) throws Exception {
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        String s = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(s).isEqualTo(status);
        return s.isEmpty() ? Map.of() : JSON.readValue(s, Map.class);
    }

    private static String phone(long adminId) { return "0109999" + String.format("%04d", adminId); }
}
