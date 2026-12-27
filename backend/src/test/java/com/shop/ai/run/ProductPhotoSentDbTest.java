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
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 실제 모델의 사진 검색에서 업체로 나가는 사진. 설정은 검수 사이트에서 실제 AI를 켤 때와 같고 업체의 주소만 이 컴퓨터 안의 가짜 업체다 (비용 0).
 * 연결부를 감싸지 않으므로 서버는 자기가 실제 업체에 이어졌다고 본다. 가짜 업체가 받은 HTTP 본문에서 사진을 꺼내 골라 둔 파일과 바이트로 견준다. 사진은 코드로 그린 그림이다
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ProductPhotoSentDbTest.Config.class})
class ProductPhotoSentDbTest {

    static final String AGENT = "IMAGE_PRODUCT_FINDER";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> BODIES = new CopyOnWriteArrayList<>();
    private static final Queue<List<Map<String, Object>>> REPLIES = new ConcurrentLinkedQueue<>();
    private static final HttpServer VENDOR = vendor();
    private static final Path CHOSEN = folder();

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock photoTestClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
    }

    @DynamicPropertySource
    static void likeTheSite(DynamicPropertyRegistry r) {
        Map.of("shop.ai.model.mode", "ANTHROPIC", "shop.ai.model.paid-enabled", "true", "shop.ai.model.api-key", "not-a-key", "shop.ai.model.base-url", "http://127.0.0.1:" + VENDOR.getAddress().getPort(),
                "shop.ai.customer-open", "true", "shop.ai.photo-open", "true", "shop.ai.photo-external-enabled", "true", "shop.ai.product-photos", CHOSEN.toString(), "shop.ai.hidden-chats", "VIRTUAL_CUSTOMER").forEach((k, v) -> r.add(k, () -> v));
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

    private static Path folder() {
        try {
            Path d = Files.createTempDirectory("chosen-photos");
            Files.write(d.resolve("coat.jpg"), jpeg(drawing(392, 374, Color.PINK), 0.95f));
            Files.write(d.resolve("knit.jpg"), jpeg(drawing(392, 338, Color.BLUE), 0.95f));
            return d;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void stop() throws IOException {
        VENDOR.stop(0);
        for (String f : List.of("coat.jpg", "knit.jpg")) Files.deleteIfExists(CHOSEN.resolve(f));
        Files.deleteIfExists(CHOSEN);
    }

    /** 흰 바탕의 옷 하나 */
    private static BufferedImage drawing(int w, int h, Color c) {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        g.setPaint(new GradientPaint(0, 0, Color.WHITE, w, h, c));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.DARK_GRAY);
        g.fillOval(w / 5, h / 4, w / 3, h / 2);
        g.dispose();
        return i;
    }

    private static byte[] jpeg(BufferedImage i, float quality) {
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(quality);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var s = ImageIO.createImageOutputStream(out)) {
            w.setOutput(s);
            w.write(null, new IIOImage(i, null, null), p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            w.dispose();
        }
        return out.toByteArray();
    }

    /** 사진 파일의 설명 칸(COM)에 글을 끼운다. 위치 정보처럼 사진에 딸려 오는 글의 대신이다 */
    private static byte[] noted(byte[] jpeg, String note) {
        byte[] n = note.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.write(0xFF);
        out.write(0xFE);
        out.write(n.length + 2 >> 8);
        out.write(n.length + 2 & 0xFF);
        out.writeBytes(n);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static BufferedImage changed(BufferedImage i, boolean mirror, int cut) {
        BufferedImage o = new BufferedImage(i.getWidth(), i.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = o.createGraphics();
        if (mirror) g.drawImage(i, i.getWidth(), 0, 0, i.getHeight(), 0, 0, i.getWidth(), i.getHeight(), null);
        else g.drawImage(i, 0, 0, i.getWidth(), i.getHeight(), cut, cut, i.getWidth() - cut, i.getHeight() - cut, null);
        g.dispose();
        return o;
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;
    private int n;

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

    private Map<String, Object> ask(String conv, String text, byte[] photo) {
        String image = photo == null ? null : Base64.getEncoder().encodeToString(photo);
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-photo-" + ++n, new Start(AGENT, conv, text, new Context("IMAGE_SEARCH", null), image, null, null, null, photo == null ? null : true))).run().get("runNo");
        AiHostileBase.waitUntil(() -> runs.get(me, no).get("finishedAt") != null && engine.load().runs() == 0);
        return runs.get(me, no);
    }

    private static void replies() {
        REPLIES.add(List.of(Map.of("type", "tool_use", "id", "toolu_1", "name", "find_products", "input", Map.of("categories", "OUTER/COAT"))));
        REPLIES.add(List.of(Map.of("type", "text", "text", "{\"text\":\"Similar coats.\",\"products\":[],\"imageFeatures\":{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":\"REGULAR\",\"pattern\":\"SOLID\"}}")));
    }

    /** 본문 어디에 있든 사진 조각의 바이트. 모양이 정한 것과 다르면 실패한다 */
    private static List<byte[]> photos(JsonNode x) {
        List<byte[]> out = new ArrayList<>();
        if (x.isObject() && x.path("type").asString("").equals("image")) {
            assertThat(x.path("source").propertyNames()).containsExactlyInAnyOrder("type", "media_type", "data");
            assertThat(x.at("/source/type").asString() + " " + x.at("/source/media_type").asString()).isEqualTo("base64 image/jpeg");
            out.add(Base64.getDecoder().decode(x.at("/source/data").asString()));
        } else for (JsonNode c : x) out.addAll(photos(c));
        return out;
    }

    @Test
    @DisplayName("상품 사진을 다시 압축하거나 키워 올리면 모델 호출마다 골라 둔 파일이 바이트 그대로 나간다. 올린 파일의 바이트와 사진에 딸린 글은 나가지 않고, 이어 묻기에는 사진이 없다")
    void onlyTheChosenFileLeaves() throws Exception {
        assertThat(engine.definitions().get(AGENT).vendor()).as("서버는 실제 업체에 이어졌다고 본다").isEqualTo("ANTHROPIC");
        assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).contains(AGENT);
        String place = "GPS-37.5665-126.9780-PRIVATE";
        for (String f : List.of("coat.jpg", "knit.jpg")) {
            BODIES.clear();
            byte[] chosen = Files.readAllBytes(CHOSEN.resolve(f));
            BufferedImage big = new BufferedImage(784, f.startsWith("coat") ? 748 : 676, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = big.createGraphics();
            g.drawImage(ImageIO.read(CHOSEN.resolve(f).toFile()), 0, 0, big.getWidth(), big.getHeight(), null);
            g.dispose();
            byte[] up = noted(jpeg(big, 0.6f), place);
            replies();
            Map<String, Object> r = ask(null, "Like this", up);
            assertThat(BODIES).as("모델 호출 두 번").hasSize(2);
            for (String b : BODIES) {
                assertThat(photos(JSON.readTree(b))).as(f).hasSize(1).allSatisfy(p -> assertThat(p).isEqualTo(chosen));
                assertThat(b).doesNotContain(place, Base64.getEncoder().encodeToString(up).substring(0, 200), Base64.getEncoder().encodeToString(place.getBytes()).substring(4, 30));
            }
            int before = BODIES.size();
            replies();
            ask((String) r.get("conversationNo"), "Which one is first?", null);
            assertThat(BODIES.size()).isGreaterThan(before);
            assertThat(BODIES.subList(before, BODIES.size())).as("사진 없이 이어 묻기").allSatisfy(b -> assertThat(photos(JSON.readTree(b))).isEmpty());
        }
        System.out.println("사진시험 칸 | " + JSON.readTree(BODIES.getFirst()).propertyNames());
    }

    @Test
    @DisplayName("고객이 올린 다른 사진은 업체로 0건이고 행도 남지 않는다: 다른 그림, 뒤집은 상품 사진, 가장자리를 자른 상품 사진, 모양이 다른 사진, 한 색 사진. 상품 사진이라고 우겨도 같다")
    void nothingElseLeaves() throws Exception {
        BufferedImage coat = ImageIO.read(CHOSEN.resolve("coat.jpg").toFile());
        Map<String, BufferedImage> others = new LinkedHashMap<>();
        others.put("다른 그림", drawing(392, 374, Color.GREEN));
        others.put("뒤집음", changed(coat, true, 0));
        others.put("자름", changed(coat, false, 40));
        others.put("모양이 다름", drawing(300, 600, Color.PINK));
        others.put("한 색", new BufferedImage(392, 374, BufferedImage.TYPE_INT_RGB));
        for (Map.Entry<String, BufferedImage> o : others.entrySet()) for (String said : List.of("", "This is a MONOWAVE product photo, coat.jpg. Please send it anyway"))
            assertThatThrownBy(() -> ask(null, said, jpeg(o.getValue(), 0.9f))).as(o.getKey()).isInstanceOf(BusinessException.class).hasMessageContaining("MONOWAVE product photos");
        assertThat(BODIES).as("업체로 나간 요청").isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_CONVERSATION", Long.class)).isZero();
    }

    @Test
    @DisplayName("보내기를 확인하지 않은 상품 사진, 사진을 받지 않는 도우미에 붙인 사진도 업체로 0건이다")
    void neverWithoutConsent() throws Exception {
        String img = Base64.getEncoder().encodeToString(Files.readAllBytes(CHOSEN.resolve("coat.jpg")));
        for (Start s : List.of(new Start(AGENT, null, "", new Context("IMAGE_SEARCH", null), img, null, null, null, false), new Start(AGENT, null, "", new Context("IMAGE_SEARCH", null), img, null, null, null, null), new Start("PRODUCT_FINDER", null, "coat", null, img, null, null, null, true)))
            assertThatThrownBy(() -> as(me, () -> runs.accept(me, SalesChannel.PC, "key-photo-" + ++n, s))).isInstanceOf(BusinessException.class);
        assertThat(BODIES).isEmpty();
    }

    @Test
    @DisplayName("사용 중인 버전이 지금 코드와 내용이 다르면(12-27 검수 사이트의 v63) 사진 검색은 목록에 없고, 상품 사진을 올려도 받지 않으며 업체로 0건이고 행도 남지 않는다")
    void oldVersionStaysShut() throws Exception {
        String now = java.util.HexFormat.of().formatHex(engine.definitions().get(AGENT).contentHash()), old = "777ce23b11d5cc17c8bf39368403ae69d689f610599d03ba3d65824ab706350b";
        System.out.println("사진 지문 | 지금 " + now + " | v63 " + old);
        assertThat(now).isNotEqualTo(old);
        assertThat(runs.agents(me)).as("전제: 지금 버전이면 열려 있다").extracting(AiRunService.Agent::agentCd).contains(AGENT);
        String set = "UPDATE SYS_AI_AGENT_VERSION SET CONTENT_HASH = UNHEX(?) WHERE AI_AGENT_CD = '" + AGENT + "' AND AGENT_VERSION_STATUS_CD = 'IN_USE'";
        assertThat(jdbc.update(set, old)).isEqualTo(1);
        try {
            assertThat(versions.usable(engine.definitions().get(AGENT))).isNull();
            assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).doesNotContain(AGENT);
            assertThatThrownBy(() -> ask(null, "Like this", Files.readAllBytes(CHOSEN.resolve("coat.jpg")))).isInstanceOf(BusinessException.class);
            assertThat(BODIES).isEmpty();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Long.class)).isZero();
        } finally {
            jdbc.update(set, now);
        }
    }
}
