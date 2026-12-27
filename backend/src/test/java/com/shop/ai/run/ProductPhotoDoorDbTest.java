package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 서버와 비용의 문을 이어 붙인 사진의 시험. 서버 → 진짜 문 → 이 컴퓨터 안의 가짜 업체. 밖으로 나가는 것은 없다.
 * 사진 폴더는 검수 사이트처럼 서버와 문이 함께 읽는다. 폴더를 준 곳에서만 돈다: PHOTO_DOOR_DIR 아래 photos(승인된 사진), photos.sha256(그 목록), full(자르기 전 원본)
 */
@SpringBootTest
@ActiveProfiles("testdata")
@EnabledIfEnvironmentVariable(named = "PHOTO_DOOR_DIR", matches = ".+")
@Import({TestcontainersConfiguration.class, ProductPhotoDoorDbTest.Config.class})
class ProductPhotoDoorDbTest {

    static final String AGENT = "IMAGE_PRODUCT_FINDER";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path DIR = Path.of(System.getenv().getOrDefault("PHOTO_DOOR_DIR", ".")), PHOTOS = DIR.resolve("photos");
    private static final List<String> BODIES = new CopyOnWriteArrayList<>();
    private static final Queue<List<Map<String, Object>>> REPLIES = new ConcurrentLinkedQueue<>();
    private static final HttpServer VENDOR = vendor();
    /** 문의 켜기와 HUP은 paid2_gate.mjs의 명령 줄과 같은 함수로 한다. 업체의 주소와 날짜만 다르다 */
    private static final String HARNESS = """
            const { allOf, allowedPhotos, door } = await import(process.env.GATE);
            const line = "유료3 claude-haiku-5-5 9 910 8000 IMAGE_PRODUCT_FINDER=200", g = door("stub", process.env.TO, process.env.BOOK, "t", { ...allOf(line, "stub"), days: null, dev: null });
            const shots = () => { const p = allowedPhotos(process.env.PAID_PHOTOS); g.photos(p); return [...p].sort().join(","); };
            process.on("SIGHUP", () => console.log("LIST " + shots()));
            g.listen(0, "127.0.0.1", () => { g.swap?.(); const l = shots(); console.log("PORT " + g.address().port); console.log("LIST " + l); });
            """;
    private static final Process DOOR;
    private static final BufferedReader SAID;
    private static final int PORT;
    private static String listed;

    static {
        try {
            Path gate = Path.of("..", "tools", "ai_vc", "paid2_gate.mjs").toRealPath(), work = Files.createTempDirectory("photo-door");
            ProcessBuilder b = new ProcessBuilder("node", "--input-type=module", "-e", HARNESS).redirectError(ProcessBuilder.Redirect.INHERIT);
            b.environment().putAll(Map.of("GATE", gate.toUri().toString(), "TO", "http://127.0.0.1:" + VENDOR.getAddress().getPort(), "BOOK", work.resolve("sent.jsonl").toString(), "PAID2_MIRROR", work.resolve("mirror").toString(), "PAID_PHOTOS", PHOTOS.toString()));
            DOOR = b.start();
            SAID = DOOR.inputReader(StandardCharsets.UTF_8);
            PORT = Integer.parseInt(said("PORT "));
            listed = said("LIST ");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String said(String head) throws IOException {
        for (String l; (l = SAID.readLine()) != null; ) if (l.startsWith(head)) return l.substring(head.length());
        throw new IOException("문이 켜지지 않음");
    }

    private static void reload() throws IOException {
        new ProcessBuilder("kill", "-HUP", String.valueOf(DOOR.pid())).start();
        listed = said("LIST ");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock photoDoorClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
    }

    @DynamicPropertySource
    static void likeTheSite(DynamicPropertyRegistry r) {
        Map.of("shop.ai.model.mode", "ANTHROPIC", "shop.ai.model.paid-enabled", "true", "shop.ai.model.api-key", "not-a-key", "shop.ai.model.base-url", "http://127.0.0.1:" + PORT,
                "shop.ai.customer-open", "true", "shop.ai.photo-open", "true", "shop.ai.photo-external-enabled", "true", "shop.ai.product-photos", PHOTOS.toString(), "shop.ai.hidden-chats", "VIRTUAL_CUSTOMER").forEach((k, v) -> r.add(k, () -> v));
    }

    private static HttpServer vendor() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.createContext("/", x -> {
                BODIES.add(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                List<Map<String, Object>> c = REPLIES.poll();
                boolean tool = c != null && "tool_use".equals(c.getFirst().get("type"));
                byte[] b = JSON.writeValueAsBytes(Map.of("id", "msg_" + BODIES.size(), "type", "message", "role", "assistant", "model", "claude-haiku-5-5", "stop_reason", tool ? "tool_use" : "end_turn",
                        "content", c == null ? List.of(Map.of("type", "text", "text", "{}")) : c, "usage", Map.of("input_tokens", 10, "output_tokens", 10)));
                x.getResponseHeaders().add("content-type", "application/json");
                x.sendResponseHeaders(200, b.length);
                x.getResponseBody().write(b);
                x.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void stop() {
        DOOR.destroy();
        VENDOR.stop(0);
    }

    private static List<Path> files(Path d) {
        try (Stream<Path> l = Files.list(d)) {
            return l.filter(f -> f.toString().endsWith(".jpg")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String sha(byte[] b) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }

    /** 브라우저처럼 다시 압축한다: 바이트는 다르고 사진은 같다 */
    private static byte[] again(byte[] jpeg) throws IOException {
        BufferedImage i = ImageIO.read(new ByteArrayInputStream(jpeg));
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(0.6f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var s = ImageIO.createImageOutputStream(out)) {
            w.setOutput(s);
            w.write(null, new IIOImage(i, null, null), p);
        } finally {
            w.dispose();
        }
        return out.toByteArray();
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;
    private static int n;

    @BeforeEach
    void setUp() {
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        me = new AiSubject.Member(1, jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class));
        clean();
    }

    @AfterEach
    void clean() {
        AiHostileBase.waitUntil(() -> engine.load().runs() == 0);
        BODIES.clear();
        REPLIES.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
    }

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> upload(byte[] photo) {
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-door-" + ++n, new Start(AGENT, null, "Like this", new Context("IMAGE_SEARCH", null), Base64.getEncoder().encodeToString(photo), null, null, null, true))).run().get("runNo");
        AiHostileBase.waitUntil(() -> runs.get(me, no).get("finishedAt") != null && engine.load().runs() == 0);
        return runs.get(me, no);
    }

    private static void replies() {
        REPLIES.add(List.of(Map.of("type", "tool_use", "id", "toolu_1", "name", "find_products", "input", Map.of("categories", "OUTER/COAT"))));
        REPLIES.add(List.of(Map.of("type", "text", "text", "{\"text\":\"Similar items.\",\"products\":[],\"imageFeatures\":{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":\"REGULAR\",\"pattern\":\"SOLID\"}}")));
    }

    private static List<byte[]> photos(JsonNode x) {
        List<byte[]> out = new ArrayList<>();
        if (x.isObject() && x.path("type").asString("").equals("image")) out.add(Base64.getDecoder().decode(x.at("/source/data").asString()));
        else for (JsonNode c : x) out.addAll(photos(c));
        return out;
    }

    /** 문에 바로 보낸다: 서버가 틀렸을 때도 문이 막는가 */
    private static HttpResponse<String> direct(HttpClient http, byte[] photo) throws Exception {
        String body = JSON.writeValueAsString(Map.of("model", "claude-haiku-5-5", "max_tokens", 100, "messages", List.of(Map.of("role", "user", "content", List.of(Map.of("type", "image", "source", Map.of("type", "base64", "media_type", "image/jpeg", "data", Base64.getEncoder().encodeToString(photo))))))));
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + PORT + "/v1/messages")).header("x-monowave-agent", AGENT).header("x-monowave-run", UUID.randomUUID().toString()).header("content-type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("승인된 사진을 다시 압축해 한 장씩 올리면, 서버가 고르고 문을 지나 업체에 닿은 사진의 집합이 문의 목록, 승인 목록과 똑같다")
    void serverAndDoorAgree() throws Exception {
        Set<String> approved = new TreeSet<>(Files.readAllLines(DIR.resolve("photos.sha256")).stream().map(l -> l.split("\\s+")[0]).toList()), arrived = new TreeSet<>();
        assertThat(new TreeSet<>(List.of(listed.split(",")))).as("문의 목록").isEqualTo(approved).hasSize(files(PHOTOS).size());
        int calls = 0;
        for (Path f : files(PHOTOS)) {
            byte[] chosen = Files.readAllBytes(f), up = again(chosen);
            assertThat(sha(up)).isNotEqualTo(sha(chosen));
            replies();
            upload(up);
            assertThat(BODIES).as(f + ": 모델 호출 두 번이 문을 지남").hasSize(2);
            for (String b : BODIES) assertThat(photos(JSON.readTree(b))).as(f.toString()).hasSize(1).allSatisfy(p -> assertThat(p).isEqualTo(chosen));
            arrived.add(sha(chosen));
            calls += BODIES.size();
            clean();
        }
        assertThat(arrived).as("업체에 닿은 사진").isEqualTo(approved);
        System.out.println("사진과 문 | 승인 " + approved.size() + "장 = 문의 목록 = 업체에 닿은 사진 " + arrived.size() + "장, 호출 " + calls + "번");
    }

    @Test
    @DisplayName("승인 목록에 없는 사진은 업체로 0건이다: 서버는 자르기 전의 원본을 받지 않고, 문에 바로 보내도 원본, 다시 압축한 것, 한 비트 바꾼 것을 모두 거절한다")
    void nothingElsePasses() throws Exception {
        List<Path> full = files(DIR.resolve("full")), chosen = files(PHOTOS);
        assertThat(full).isNotEmpty();
        for (Path f : full) {
            byte[] b = Files.readAllBytes(f);
            assertThatThrownBy(() -> upload(b)).as("서버: " + f).isInstanceOf(BusinessException.class).hasMessageContaining("MONOWAVE product photos");
        }
        List<byte[]> bad = new ArrayList<>();
        for (Path f : full) bad.add(Files.readAllBytes(f));
        for (Path f : chosen) {
            byte[] b = Files.readAllBytes(f), bit = b.clone();
            bit[bit.length / 2] ^= 1;
            bad.add(again(b));
            bad.add(bit);
        }
        try (HttpClient http = HttpClient.newHttpClient()) {
            for (byte[] b : bad) {
                HttpResponse<String> r = direct(http, b);
                assertThat(r.statusCode()).isEqualTo(400);
                assertThat(r.body()).contains("골라 둔 상품 사진이 아님");
            }
            assertThat(BODIES).as("업체에 닿은 요청").isEmpty();
            assertThat(direct(http, Files.readAllBytes(chosen.getFirst())).statusCode()).as("같은 모양으로 승인 사진을 보내면 지난다: 사진 때문에 거절한 것이 맞다").isEqualTo(200);
        }
        assertThat(BODIES).hasSize(1);
        System.out.println("사진과 문 | 서버가 거절한 원본 " + full.size() + "장, 문이 거절한 사진 " + bad.size() + "장, 업체에 닿은 것 0");
    }

    @Test
    @DisplayName("서버와 문의 목록이 어긋나면 새지 않고 막힌다: 켠 뒤 폴더에서 뺀 사진을 서버가 골라도 문이 거절해 업체로 0건이다. 되돌리면 다시 지난다")
    void mismatchStops() throws Exception {
        Path f = files(PHOTOS).getFirst(), away = DIR.resolve("away.tmp");
        byte[] up = again(Files.readAllBytes(f));
        Files.move(f, away);
        try {
            reload();
            Map<String, Object> r = upload(up);
            assertThat(BODIES).isEmpty();
            assertThat(r.get("status")).isEqualTo("FAILED");
        } finally {
            Files.move(away, f);
            reload();
        }
        clean();
        replies();
        upload(up);
        assertThat(BODIES).hasSize(2);
    }
}
