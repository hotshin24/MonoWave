package com.shop.sourcing;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.sourcing.service.MaterialService;
import com.shop.sourcing.service.MaterialService.EditMaterial;
import com.shop.sourcing.service.MaterialService.NewMaterial;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 부자재 마스터 (4차). 관리자이 쓴다. 커밋되므로 끝나면 이번 행을 지운다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, com.shop.EvidencePdfTestConfiguration.class})
class MaterialTest {

    static final String PW = "Shop!Pass2026", URL = "/api/admin/materials";
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired JdbcTemplate jdbc;
    @Autowired MaterialService materials;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired FakeNotificationVendorClient sms;

    long maxMaterial, maxSession, maxCode, maxSend, maxAccess, maxAction, maxRole;
    List<Map<String, Object>> admins;

    @BeforeEach
    void save() {
        maxMaterial = max("MATERIAL_ID", "SCM_MATERIAL");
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
        jdbc.update("UPDATE SCM_MATERIAL SET SUBSTITUTE_MATERIAL_ID = NULL WHERE MATERIAL_ID > ?", maxMaterial);
        jdbc.update("DELETE FROM SCM_MATERIAL WHERE MATERIAL_ID > ?", maxMaterial);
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
    @DisplayName("등록하면 다음 코드로 바로 사용 중. 고칠 수 있는 것은 이름, 규격, 색상, 대체 부자재뿐이고 종류와 단위는 그대로")
    void registerAndEdit() {
        long a = zipper("5호 메탈 지퍼"), b = zipper("5호 비슬론 지퍼");
        Map<String, Object> r = materials.get(a);
        assertThat(r.get("materialCd").toString()).matches("TR\\d{5}");
        assertThat(number(b)).isEqualTo(number(a) + 1);
        assertThat(r).containsEntry("useYn", "Y").containsEntry("materialKindCd", "ZIPPER").containsEntry("stockUnitCd", "EA").containsEntry("specDesc", "60cm");
        run(() -> { materials.edit(a, new EditMaterial(0, " 5호 메탈 지퍼 블랙 ", " ", null, b)); return null; });
        r = materials.get(a);
        assertThat(r.get("materialNm")).isEqualTo("5호 메탈 지퍼 블랙");
        assertThat(r.get("specDesc")).isNull();
        assertThat(r.get("substituteMaterialCd")).isEqualTo(materials.get(b).get("materialCd"));
        assertThat(r).containsEntry("materialKindCd", "ZIPPER").containsEntry("stockUnitCd", "EA");
        assertThat(((Number) r.get("rowVer")).longValue()).isEqualTo(1);
        refused(() -> { materials.edit(a, new EditMaterial(0, "늦은 저장", null, null, null)); return null; }, ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(materials.get(a).get("materialNm")).isEqualTo("5호 메탈 지퍼 블랙");
    }

    @Test
    @DisplayName("틀린 값은 저장하지 않는다: 없는 종류와 단위, 빈 이름, 긴 이름, 자기 자신이나 없는 부자재를 대체로")
    void invalid() {
        for (NewMaterial f : List.of(new NewMaterial("FABRIC", "울", null, null, "M"), new NewMaterial(null, "울", null, null, "M"), new NewMaterial("BUTTON", "단추", null, null, "BOX"),
                new NewMaterial("BUTTON", "단추", null, null, null), new NewMaterial("BUTTON", "  ", null, null, "EA"), new NewMaterial("BUTTON", "가".repeat(35), null, null, "EA"),
                new NewMaterial("BUTTON", "단추", "가".repeat(68), null, "EA"), new NewMaterial("BUTTON", "단추", null, "가".repeat(35), "EA")))
            refused(() -> materials.register(f), ErrorCode.MATERIAL_INPUT_INVALID);
        assertThat(max("MATERIAL_ID", "SCM_MATERIAL")).isEqualTo(maxMaterial);
        long a = zipper("지퍼");
        refused(() -> { materials.edit(a, new EditMaterial(0, "지퍼", null, null, a)); return null; }, ErrorCode.MATERIAL_INPUT_INVALID);
        refused(() -> { materials.edit(a, new EditMaterial(0, "지퍼", null, null, a + 1000)); return null; }, ErrorCode.MATERIAL_INPUT_INVALID);
        refused(() -> { materials.stop(a + 1000, 0, "OTHER", "x", null); return null; }, ErrorCode.MATERIAL_NOT_FOUND);
    }

    @Test
    @DisplayName("사용 중지는 사유가 있어야 하고 기타면 상세 사유도. 다시 사용하면 사유가 비고, 대체 부자재는 남는다")
    void stopAndResume() {
        long a = zipper("단종 지퍼"), b = zipper("새 지퍼");
        refused(() -> { materials.stop(a, 0, null, null, null); return null; }, ErrorCode.MATERIAL_INPUT_INVALID);
        refused(() -> { materials.stop(a, 0, "OTHER", " ", null); return null; }, ErrorCode.MATERIAL_INPUT_INVALID);
        refused(() -> { materials.resume(a, 0); return null; }, ErrorCode.MATERIAL_STATE_CONFLICT);
        run(() -> { materials.stop(a, 0, "REPLACED", null, b); return null; });
        assertThat(materials.get(a)).containsEntry("useYn", "N").containsEntry("materialStopReasonCd", "REPLACED").containsEntry("substituteMaterialId", b);
        refused(() -> { materials.stop(a, 1, "REPLACED", null, null); return null; }, ErrorCode.MATERIAL_STATE_CONFLICT);
        assertThat(ids(materials.list("ZIPPER", "N", "단종", 1, 50))).containsExactly(a);
        assertThat(ids(materials.list(null, "Y", "단종", 1, 50))).isEmpty();
        run(() -> { materials.resume(a, 1); return null; });
        Map<String, Object> r = materials.get(a);
        assertThat(r).containsEntry("useYn", "Y").containsEntry("substituteMaterialId", b);
        assertThat(r.get("materialStopReasonCd")).isNull();
        assertThat(r.get("materialStopReasonCn")).isNull();
        refused(() -> materials.list(null, null, null, 0, 50), ErrorCode.MATERIAL_INPUT_INVALID);
        refused(() -> materials.list(null, null, null, 1, 101), ErrorCode.MATERIAL_INPUT_INVALID);
    }

    @Test
    @DisplayName("지운 부자재의 코드는 다시 쓰지 않는다")
    void codeNotReused() {
        long a = zipper("지울 지퍼");
        int n = number(a);
        jdbc.update("UPDATE SCM_MATERIAL SET DELETED_AT = '2026-12-06 12:00:00', DELETED_BY_TYPE_CD = 'ADMIN', DELETED_BY = '7' WHERE MATERIAL_ID = ?", a);
        assertThat(number(zipper("다음 지퍼"))).isEqualTo(n + 1);
        refused(() -> materials.get(a), ErrorCode.MATERIAL_NOT_FOUND);
    }

    @Test
    @DisplayName("동시에 여덟 명이 등록해도 모두 저장되고 코드가 겹치지 않는다. 같은 화면에서 동시에 고치면 한 명만 저장된다")
    void concurrent() throws Exception {
        List<Callable<Object>> jobs = new ArrayList<>();
        for (int i = 0; i < 8; i++) { int k = i; jobs.add(() -> (Object) number(zipper("동시 " + k))); }
        List<Object> r = together(jobs);
        assertThat(new HashSet<>(r)).hasSize(8).allMatch(x -> x instanceof Integer);
        long a = zipper("함께 고침");
        r = together(List.of(() -> { run(() -> { materials.edit(a, new EditMaterial(0, "갑", null, null, null)); return null; }); return "저장"; },
                () -> { run(() -> { materials.stop(a, 0, "SUPPLY_ENDED", null, null); return null; }); return "저장"; }));
        assertThat(r).filteredOn("저장"::equals).hasSize(1);
        assertThat(r).filteredOn(x -> x instanceof BusinessException e && e.code() == ErrorCode.ROW_VERSION_CONFLICT).hasSize(1);
        assertThat(((Number) materials.get(a).get("rowVer")).longValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("HTTP: 협력사 메뉴의 등록 권한이 있어야 쓰고, 로그인이 없으면 401, 끝난 일마다 작업 로그 1행이고 거절은 남지 않는다")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{7, 9}) jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        for (long[] r : new long[][]{{7, 140}, {9, 141}})
            jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, '2026-10-01', 1, 'ADMIN', '1', '2026-10-01')", r[0], r[1]);
        Login writer = login("md.kim", 7), none = login("qa.park", 9);
        String body = "{\"materialKindCd\": \"BUTTON\", \"materialNm\": \"뿔단추\", \"specDesc\": \"20mm\", \"stockUnitCd\": \"EA\"}";
        ok(get(URL), null, 401);
        ok(none.with(post(URL)), body, 403);   // 생산 결재자는 협력사 메뉴의 권한이 없다
        ok(none.with(get(URL)), null, 403);
        Map<?, ?> m = ok(writer.with(post(URL)), body, 201);
        String one = URL + "/" + m.get("materialId");
        ok(writer.with(post(URL)), "{\"materialKindCd\": \"BUTTON\"}", 400);
        ok(writer.with(put(one)), "{\"rowVer\": 0, \"materialNm\": \"뿔단추 20\"}", 200);
        ok(writer.with(post(one + "/stop")), "{\"rowVer\": 1, \"reasonCd\": \"SUPPLY_ENDED\"}", 200);
        ok(writer.with(post(one + "/stop")), "{\"rowVer\": 2, \"reasonCd\": \"SUPPLY_ENDED\"}", 409);
        ok(writer.with(post(one + "/resume")), "{\"rowVer\": 2}", 200);
        ok(none.with(post(one + "/resume")), "{\"rowVer\": 3}", 403);
        Map<?, ?> l = ok(writer.with(get(URL + "?kind=BUTTON&q=" + m.get("materialCd"))), null, 200);
        assertThat(l.get("totalCnt")).isEqualTo(1);
        assertThat(ok(writer.with(get(one)), null, 200).get("materialNm")).isEqualTo("뿔단추 20");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'SCM_MATERIAL'", Integer.class, maxAction)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT CREATED_BY FROM SCM_MATERIAL WHERE MATERIAL_ID = ?", String.class, m.get("materialId"))).isEqualTo("7");
    }

    // ---------------------------------------------------------------- 도우미

    private long zipper(String nm) { return run(() -> materials.register(new NewMaterial("ZIPPER", nm, "60cm", "블랙", "EA"))); }

    private int number(long id) { return Integer.parseInt(jdbc.queryForObject("SELECT MATERIAL_CD FROM SCM_MATERIAL WHERE MATERIAL_ID = ?", String.class, id).substring(2)); }

    private static List<Long> ids(Map<String, Object> page) { return ((List<?>) page.get("items")).stream().map(x -> ((Number) ((Map<?, ?>) x).get("materialId")).longValue()).toList(); }

    private long max(String col, String table) { return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class); }

    private static <T> T run(java.util.function.Supplier<T> s) { return ActorContext.callAs(Actor.admin(7L), s::get); }

    private void refused(java.util.function.Supplier<?> s, ErrorCode code) {
        assertThatThrownBy(() -> run(s)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static List<Object> together(List<Callable<Object>> jobs) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService ex = Executors.newFixedThreadPool(jobs.size())) {
            List<Future<Object>> fs = new ArrayList<>();
            for (Callable<Object> j : jobs) fs.add(ex.submit(() -> { go.await(); try { return j.call(); } catch (BusinessException e) { return e; } }));
            go.countDown();
            List<Object> r = new ArrayList<>();
            for (Future<Object> f : fs) r.add(f.get());
            return r;
        }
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
