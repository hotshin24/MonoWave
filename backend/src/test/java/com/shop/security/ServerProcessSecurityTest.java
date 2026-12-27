package com.shop.security;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 보안 E1, A2, A3, : 시험용 스프링 설정 없이, 운영 코드만 든 서버를 따로 켜고 끈다(강제 종료 포함). 모델과 외부 업체는 모두 가짜이고 밖으로 나가는 호출은 없다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ServerProcessSecurityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String APP_PW = "s23-app-" + UUID.randomUUID(), QUESTION = "coat for s23";

    @TempDir static Path tmp;
    private MySQLContainer mysql;
    private JdbcTemplate jdbc;
    private final Map<String, String> good = new LinkedHashMap<>();
    private final List<Process> running = new ArrayList<>();
    private final HttpClient http = HttpClient.newHttpClient();
    private int port;

    @BeforeAll
    void database() throws Exception {
        mysql = new MySQLContainer("mysql:8.4").withDatabaseName("shop").withPassword("s23-root-" + UUID.randomUUID()).withCommand("mysqld", "--event-scheduler=OFF").withConfigurationOverride("mysql-conf").withEnv("TZ", "Asia/Seoul");
        mysql.start();
        var ds = new DriverManagerDataSource(mysql.getJdbcUrl() + "?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&allowPublicKeyRetrieval=true&useSSL=false", "root", mysql.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE USER 's23_app'@'%' IDENTIFIED BY '" + APP_PW + "'");
        good.put("SHOP_ENVIRONMENT", "test");
        good.put("MYSQL_HOST", mysql.getHost());
        good.put("MYSQL_PORT", String.valueOf(mysql.getMappedPort(3306)));
        good.put("MYSQL_DATABASE", "shop");
        good.put("MYSQL_USER", "s23_app");
        good.put("MYSQL_PASSWORD", APP_PW);
        good.put("MYSQL_OWNER_USER", "root");
        good.put("MYSQL_OWNER_PASSWORD", mysql.getPassword());
        for (String k : List.of("SHOP_CRYPTO_ENC_KEY_1", "SHOP_CRYPTO_HMAC_KEY_1", "SHOP_CRYPTO_CI_HMAC_KEY", "SHOP_JWT_MEMBER_KEY")) good.put(k, key());
        good.put("SPRING_FLYWAY_LOCATIONS", "classpath:db/migration,classpath:db/callback,filesystem:" + Path.of("src/test/resources/db/testdata").toAbsolutePath());
        good.put("SHOP_BATCH_SCHEDULING_ENABLED", "false");
        good.put("SHOP_AI_MODEL_MODE", "FAKE");
        // 이 질문에는 답하지 않는 가짜 모델: 부르는 도중에 서버를 죽이려고
        good.put("SHOP_AI_FAKE_SCRIPT", Files.writeString(tmp.resolve("script.json"), "[{\"agent\":\"PRODUCT_FINDER\",\"contains\":\"" + QUESTION + "\",\"silent\":true}]").toString());
    }

    @AfterEach
    void stop() { running.forEach(Process::destroyForcibly); running.clear(); }

    @AfterAll
    void close() { mysql.stop(); }

    private static String key() { byte[] b = new byte[32]; new SecureRandom().nextBytes(b); return Base64.getEncoder().encodeToString(b); }

    /** 시험 코드와 시험 설정을 뺀 클래스 경로로, 물려받은 환경 변수 없이 켠다 */
    private Process launch(Map<String, String> env, Path log, String... args) throws Exception {
        String cp = Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
                .filter(p -> !p.replace('\\', '/').matches(".*/build/(classes/java/test|resources/test)/?")).collect(Collectors.joining(File.pathSeparator));
        assertThat(cp).contains("classes/java/main");
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx700m", "-cp", cp, "com.shop.ShopApplication", "--server.port=" + port));
        cmd.addAll(List.of(args));
        ProcessBuilder b = new ProcessBuilder(cmd).directory(tmp.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        b.environment().clear();
        b.environment().putAll(env);
        Process p = b.start();
        running.add(p);
        return p;
    }

    private Process server(String name, String... args) throws Exception {
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        Path log = tmp.resolve(name + ".log");
        Process p = launch(good, log, args);
        long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(6);
        while (true) {
            if (!p.isAlive()) throw new AssertionError("서버가 꺼짐\n" + tail(log));
            try { if (send("GET", "/api/products/delivery-policy", null, null).statusCode() == 200) return p; } catch (java.io.IOException e) { /* 아직 */ }
            if (System.nanoTime() > end) throw new AssertionError("6분 안에 켜지지 않음\n" + tail(log));
            Thread.sleep(500);
        }
    }

    private static String tail(Path log) throws Exception { String s = Files.readString(log); return s.length() > 6000 ? s.substring(s.length() - 6000) : s; }

    private HttpResponse<String> send(String method, String path, String token, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("X-Sales-Channel", "APP").header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) b.header("Authorization", "Bearer " + token);
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode ok(HttpResponse<String> r, int status) {
        assertThat(r.statusCode()).as(r.body()).isEqualTo(status);
        return r.body().isBlank() ? null : JSON.readTree(r.body());
    }

    private record Joined(String token, HttpResponse<String> webLogin) {}

    private Joined join() throws Exception {
        String txn = ok(send("POST", "/api/members/identity-verifications", null, "{\"method\":\"MOBILE_PHONE\",\"purpose\":\"JOIN\"}"), 200).path("transactionNo").asString();
        send("POST", "/api/members/identity-verifications/" + txn + "/demo-subject", null, "{\"subject\":\"NEW_PERSON\"}");
        HttpResponse<String> done = send("POST", "/api/members/identity-verifications/" + txn + "/complete", null, null);
        String cookie = done.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("SHOP_JOIN=")).findFirst().orElseThrow().split(";")[0];
        String email = "s23-" + UUID.randomUUID() + "@example.com";
        ok(send("POST", "/api/members/signup", null, "{\"email\":\"" + email + "\",\"password\":\"S23!member2026\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},"
                + "{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]}", "Cookie", cookie), 201);
        String login = "{\"email\":\"" + email + "\",\"password\":\"S23!member2026\",\"deviceIdentifier\":\"" + UUID.randomUUID() + "\"}";
        String token = ok(send("POST", "/api/members/login", null, login), 200).path("accessToken").asString();
        HttpRequest web = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/members/login")).header("X-Sales-Channel", "PC").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(login)).build();
        return new Joined(token, http.send(web, HttpResponse.BodyHandlers.ofString()));
    }

    private HttpResponse<String> ask(String token, String question) throws Exception {
        return send("POST", "/api/members/ai/runs", token, "{\"agentCd\":\"PRODUCT_FINDER\",\"question\":\"" + question + "\"}", "Idempotency-Key", UUID.randomUUID().toString());
    }

    private void openAi() {
        assertThat(jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET AGENT_VERSION_STATUS_CD = 'IN_USE', USE_STARTED_AT = NOW(6), USE_STARTED_BY_ADMIN_USER_ID = 1, UPDATED_BY_TYPE_CD = 'ADMIN', UPDATED_BY = '1', UPDATED_AT = NOW(6)"
                + " WHERE AI_AGENT_CD = 'PRODUCT_FINDER' AND AGENT_VERSION_STATUS_CD = 'REGISTERED'")).isEqualTo(1);
    }

    private long count(String from) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Long.class); }

    private void until(String what, java.util.function.BooleanSupplier ok, int seconds) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError(seconds + "초 안에 안 됨: " + what + " " + jdbc.queryForList("SELECT AI_RUN_ID, AI_RUN_STATUS_CD, FAILURE_REASON_CD, EXPIRES_AT FROM SYS_AI_RUN"));
            Thread.sleep(300);
        }
    }

    @Test
    @DisplayName("E1: 환경 이름이 없거나 모르는 이름이거나 키가 없으면 서버가 0이 아닌 코드로 꺼지고, 까닭은 남기되 비밀 값은 적지 않는다")
    void badSettingsRefuse() throws Exception {
        Map<String, String[]> cases = new LinkedHashMap<>();   // 이름 -> {바꿀 칸, 값(null이면 뺌), 로그에 있어야 할 말}
        cases.put("환경 이름 없음", new String[]{"SHOP_ENVIRONMENT", null, "SHOP_ENVIRONMENT"});
        cases.put("운영인데 가짜 업체", new String[]{"SHOP_ENVIRONMENT", "production", "업체가 가짜"});
        cases.put("모르는 환경 이름", new String[]{"SHOP_ENVIRONMENT", "prod", "SHOP_ENVIRONMENT"});
        cases.put("암호화 키 없음", new String[]{"SHOP_CRYPTO_ENC_KEY_1", null, "ropertiesKeyProvider"});
        cases.put("토큰 키 없음", new String[]{"SHOP_JWT_MEMBER_KEY", null, "wtService"});
        cases.put("DB 암호 틀림", new String[]{"MYSQL_OWNER_PASSWORD", "s23-wrong-" + UUID.randomUUID(), "Access denied"});
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        int n = 0;
        for (var e : cases.entrySet()) {
            Map<String, String> env = new LinkedHashMap<>(good);
            env.put("SPRING_FLYWAY_LOCATIONS", "classpath:db/migration,classpath:db/callback");   // 테스트 데이터는 서버가 정말 켜지는 시험에서 한 번만
            String[] c = e.getValue();
            if (c[1] == null) env.remove(c[0]); else env.put(c[0], c[1]);
            Path log = tmp.resolve("bad" + n++ + ".log");
            Process p = launch(env, log);
            assertThat(p.waitFor(3, TimeUnit.MINUTES)).as(e.getKey() + ": 꺼져야 하는데 켜져 있음").isTrue();
            String out = Files.readString(log);
            assertThat(p.exitValue()).as(e.getKey() + "\n" + tail(log)).isNotZero();
            assertThat(out).as(e.getKey()).contains(c[2]);
            for (String k : env.keySet()) if (k.matches(".*(KEY|PASSWORD).*")) assertThat(out).as(e.getKey() + ": 로그에 " + k + "의 값").doesNotContain(env.get(k));
        }
    }

    @Test
    @DisplayName("A3·A2·W3·E1: 모델을 부르는 도중 서버를 죽이고 다시 켜면 예약한 돈은 그대로 세고 모델을 저절로 다시 부르지 않는다. 정책을 읽을 수 없으면 묻지 못하고, 고치면 된다")
    void restartKeepsMoneyAndDoesNotCallAgain() throws Exception {
        server("first");
        Joined a = join(), b = join();
        // E1: 따로 정하지 않았을 때의 쿠키와 주소
        assertThat(a.webLogin().headers().allValues("Set-Cookie")).filteredOn(c -> c.startsWith("SHOP_RT=")).singleElement().asString().contains("Secure").contains("HttpOnly").contains("SameSite=Strict");
        assertThat(a.webLogin().body()).doesNotContain("refreshToken\":\"");
        for (String closed : List.of("/v3/api-docs", "/swagger-ui/index.html", "/actuator", "/actuator/env", "/actuator/heapdump")) assertThat(send("GET", closed, null, null).statusCode()).as(closed).isEqualTo(404);

        openAi();
        ok(ask(a.token(), QUESTION), 202);
        until("모델을 부르는 중", () -> count("SYS_AI_MODEL_CALL WHERE MODEL_CALL_STATUS_CD = 'REQUESTED'") == 1, 30);
        Map<String, Object> run = jdbc.queryForMap("SELECT AI_RUN_ID, AI_RUN_STATUS_CD, EXPECTED_COST_AMT FROM SYS_AI_RUN");
        assertThat(run).containsEntry("AI_RUN_STATUS_CD", "RUNNING");
        java.math.BigDecimal reserved = (java.math.BigDecimal) run.get("EXPECTED_COST_AMT");
        assertThat(reserved).isPositive();

        stop();   // SIGKILL
        good.put("SPRING_FLYWAY_LOCATIONS", "classpath:db/migration,classpath:db/callback");   // 테스트 데이터는 처음 한 번만
        server("second", "--shop.security.webhook-rate-limit.requests=3");
        Thread.sleep(3000);
        assertThat(count("SYS_AI_MODEL_CALL")).as("다시 켠 서버가 저절로 부른 것").isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT AI_RUN_STATUS_CD, EXPECTED_COST_AMT FROM SYS_AI_RUN")).containsEntry("AI_RUN_STATUS_CD", "RUNNING").containsEntry("EXPECTED_COST_AMT", reserved);

        // 죽은 실행이 잡은 돈을 다시 켠 서버도 센다: 남은 한도가 한 건 몫보다 조금 모자라면 다른 회원도 묻지 못한다
        String where = " WHERE CODE_CD = 'CUSTOMER_DAILY_COST_LIMIT'", limit = "UPDATE SYS_CODE SET ATTR1_VAL = ?" + where;
        String old = jdbc.queryForObject("SELECT ATTR1_VAL FROM SYS_CODE" + where, String.class);
        assertThat(jdbc.update(limit, reserved.multiply(new java.math.BigDecimal("1.9")).setScale(4, java.math.RoundingMode.DOWN).toPlainString())).isEqualTo(1);
        HttpResponse<String> over = ask(b.token(), "black coat");
        assertThat(over.statusCode()).as(over.body()).isEqualTo(429);
        jdbc.update(limit, old);

        // A2: 정책 표를 읽을 수 없으면 실행도 호출도 만들지 않는다
        jdbc.execute("RENAME TABLE SYS_CODE TO SYS_CODE_S23");
        HttpResponse<String> blind;
        try { blind = ask(b.token(), "black coat"); } finally { jdbc.execute("RENAME TABLE SYS_CODE_S23 TO SYS_CODE"); }
        assertThat(blind.statusCode()).as(blind.body()).isGreaterThanOrEqualTo(500);
        assertThat(blind.body()).doesNotContain("SYS_CODE").doesNotContain("SQL");
        assertThat(count("SYS_AI_RUN")).isEqualTo(1);
        assertThat(count("SYS_AI_MODEL_CALL")).isEqualTo(1);

        // 만료되면 닫고, 답을 못 받은 호출은 쓴 것으로 센다
        jdbc.update("UPDATE SYS_AI_RUN SET EXPIRES_AT = NOW(6) - INTERVAL 1 MINUTE");
        until("만료된 실행 닫기", () -> count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD = 'FAILED' AND FAILURE_REASON_CD = 'SERVER_STOPPED'") == 1, 90);
        assertThat(jdbc.queryForObject("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN", java.math.BigDecimal.class)).isPositive().isLessThanOrEqualTo(reserved);
        assertThat(count("SYS_AI_MODEL_CALL WHERE USAGE_VERIFIED_YN = 'N' AND MODEL_CALL_STATUS_CD = 'FAILED'")).isEqualTo(1);
        // 고친 뒤에는 된다
        ok(ask(b.token(), "black coat"), 202);
        until("새 질문의 답", () -> count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('SUCCEEDED', 'PARTIALLY_SUCCEEDED')") == 1, 60);

        // : 앞단이 붙인 진짜 주소로 센다. 보내는 쪽이 앞에 다른 주소를 끼워도 한도를 피하지 못하고, 다른 고객은 막히지 않는다
        for (int i = 0; i < 4; i++) {
            int status = send("POST", "/api/pg/webhooks/NOPE", null, "{}", "X-Forwarded-For", "198.51.100." + i + ", 203.0.113.9").statusCode();
            if (i < 3) assertThat(status).as(i + "번째").isEqualTo(400); else assertThat(status).as("한도를 넘은 것").isEqualTo(429);
        }
        assertThat(send("POST", "/api/pg/webhooks/NOPE", null, "{}", "X-Forwarded-For", "203.0.113.10").statusCode()).isEqualTo(400);
    }
}
