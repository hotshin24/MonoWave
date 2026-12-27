package com.shop.security;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberWithdrawalBatchService;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 보안 P3 : 거래가 없는 회원이 탈퇴를 마치면 이름, 전화, 이메일, 주소가 DB 어디에도 남지 않는다. 지우는 코드가 아는 표만 보지 않고
 * 모든 표의 글 칸, 암호문 칸(풀어서), 해시 칸을 훑는다. 남아도 되는 것은 다시 가입할 때 견주는 CI 해시뿐이다(재가입 제한 기간).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, WithdrawalResidueTest.Clocks.class})
class WithdrawalResidueTest {

    static final String PW = "Shop!2026pw", NAME = "흔적찾기이", PHONE = "01089998250", EMAIL = "s23-residue@example.com", NEXT_EMAIL = "s23-next@example.com", ROAD = "서울특별시 흔적구 찾기로 2323", DETAIL = "흔적동 923호";

    static class TestClock extends Clock {
        volatile Duration offset = Duration.ZERO;
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.now().plus(offset); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        TestClock testClock() { return new TestClock(); }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;
    @Autowired TestClock clock;
    @Autowired MemberWithdrawalBatchService batch;

    @Test
    @DisplayName("탈퇴를 마친 회원의 이름·전화·이메일·주소를 모든 표에서 찾는다: 평문, 암호문을 푼 값, 해시. 탈퇴 전에는 같은 방법으로 찾아진다")
    void nothingLeft() throws Exception {
        String ci = "S23-CI-" + UUID.randomUUID();
        String txn = JsonPath.read(send(post("/api/members/identity-verifications"), null, "{\"method\":\"MOBILE_PHONE\"}", 200), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, NAME, LocalDate.of(1993, 7, 2), "FEMALE", false, "010-8999-8250", "KT", ci));
        Cookie join = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
        String no = JsonPath.read(send(post("/api/members/signup").cookie(join), null, "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PW
                + "\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]}", 201), "$.memberNo");
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class, no);
        String access = JsonPath.read(send(post("/api/members/login"), null, "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"s23\"}", 200), "$.accessToken");
        send(post("/api/members/me/addresses"), access, "{\"aliasNm\":\"흔적집\",\"recipientNm\":\"" + NAME + "\",\"recipientPhone\":\"010-8999-8250\",\"postalCode\":\"06236\",\"roadAddr\":\"" + ROAD
                + "\",\"detailAddress\":\"" + DETAIL + "\",\"legalDongCd\":\"1168010100\",\"deliveryPlaceCd\":\"DOOR\",\"entranceAccessMethodCd\":\"PASSWORD\",\"entranceAccess\":\"#1234\",\"makeDefault\":true}", 201);
        send(post("/api/members/me/email-change"), access, "{\"email\":\"" + NEXT_EMAIL + "\"}", 204);

        TreeSet<String> before = residue(ci);
        System.out.println("[P3] 탈퇴 전 " + before);
        assertThat(before).as("찾는 방법이 맞는지: 가입 직후에는 보여야 한다").anyMatch(x -> x.startsWith("MBR_MEMBER.MEMBER_NM")).anyMatch(x -> x.contains("EMAIL_ENC")).anyMatch(x -> x.contains("EMAIL_HASH"))
                .anyMatch(x -> x.contains("MOBILE_PHONE_NUMBER_HASH")).anyMatch(x -> x.startsWith("MBR_DELIVERY_ADDRESS."));

        send(post("/api/members/me/withdrawal"), access, "{\"password\":\"" + PW + "\",\"reasonCd\":\"LOW_USAGE\"}", 200);
        clock.offset = Duration.ofDays(7).plusMinutes(1);
        batch.confirmWithdrawals();
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id)).isEqualTo("WITHDRAWN");

        // 인증번호 행은 만든 날부터 7일 뒤 DB 작업이 지운다. 탈퇴 확정이 7일 뒤라 그 작업도 돌았다고 본다
        jdbc.update("UPDATE SYS_VERIFICATION_CODE SET CREATED_AT = CREATED_AT - INTERVAL 9 DAY, EXPIRES_AT = EXPIRES_AT - INTERVAL 9 DAY");
        jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");

        TreeSet<String> after = residue(ci);
        System.out.println("[P3] 탈퇴 뒤 " + after);
        assertThat(after).as("탈퇴를 마친 뒤 남은 것").containsExactly(
                "MBR_EXTERNAL_IDENTITY_LOG.CI_HASH = CI 해시",    // 본인인증 기록은 기록한 달의 말일부터 1년 보관한다 (컬럼 검토)
                "MBR_MEMBER.REJOIN_CHECK_CI_HASH = CI 해시");    // 재가입 혜택 제한을 보는 6개월
    }

    /** 표.칸 = 무엇. 파티션이나 이력도 가리지 않는다 */
    private TreeSet<String> residue(String ci) {
        TreeSet<String> found = new TreeSet<>();
        Map<String, String> plain = Map.of("이름", NAME, "전화", PHONE, "전화 뒤", "5858-2323", "이메일", EMAIL, "새 이메일", NEXT_EMAIL, "도로명", "찾기로 2323", "상세 주소", DETAIL);
        List<String[]> hashes = new ArrayList<>();
        for (var e : Map.of("전화 해시", PHONE, "이메일 해시", EMAIL, "새 이메일 해시", NEXT_EMAIL).entrySet())
            for (byte[] h : hasher.hmacAllVersions(e.getValue())) hashes.add(new String[]{e.getKey(), HexFormat.of().withUpperCase().formatHex(h)});
        hashes.add(new String[]{"CI 해시", HexFormat.of().withUpperCase().formatHex(hasher.ci(ci))});
        for (Map<String, Object> col : jdbc.queryForList("SELECT c.TABLE_NAME AS T, c.COLUMN_NAME AS C, c.DATA_TYPE AS D FROM information_schema.COLUMNS c JOIN information_schema.TABLES t"
                + " ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME WHERE c.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE'"
                + " AND c.DATA_TYPE IN ('char', 'varchar', 'text', 'mediumtext', 'longtext', 'json', 'binary', 'varbinary', 'blob', 'mediumblob', 'longblob')")) {
            String t = (String) col.get("T"), c = (String) col.get("C"), type = (String) col.get("D"), at = t + "." + c + " = ";
            if (t.equals("flyway_schema_history")) continue;
            if (type.contains("binary") || type.contains("blob")) {
                for (String[] h : hashes) if (jdbc.queryForObject("SELECT COUNT(*) FROM `" + t + "` WHERE `" + c + "` = UNHEX(?)", Integer.class, h[1]) > 0) found.add(at + h[0]);
                if (c.endsWith("_ENC")) for (byte[] b : jdbc.queryForList("SELECT `" + c + "` FROM `" + t + "` WHERE `" + c + "` IS NOT NULL", byte[].class)) {
                    String text;
                    try { text = cipher.decryptToString(b); } catch (RuntimeException e) { continue; }   // 다른 자료의 표시용 값
                    plain.forEach((k, v) -> { if (text.contains(v)) found.add(at + k + " (암호문)"); });
                }
            } else plain.forEach((k, v) -> {
                if (jdbc.queryForObject("SELECT COUNT(*) FROM `" + t + "` WHERE INSTR(CAST(`" + c + "` AS CHAR), ?) > 0", Integer.class, v) > 0) found.add(at + k);
            });
        }
        return found;
    }

    private String send(MockHttpServletRequestBuilder b, String access, String json, int expected) throws Exception {
        b.header("X-Sales-Channel", "APP").contentType(MediaType.APPLICATION_JSON).content(json);
        if (access != null) b.header("Authorization", "Bearer " + access);
        MvcResult r = mvc.perform(b).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expected);
        return r.getResponse().getContentAsString();
    }
}
