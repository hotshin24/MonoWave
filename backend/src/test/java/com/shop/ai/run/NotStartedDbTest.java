package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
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

import javax.imageio.ImageIO;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 서버의 스위치(사진, 보안, 사이즈 글, AI 의견, 고객 공개)를 모두 켜 둔 실제 모델의 서버라도, "사용 시작"을 하지 않은 서비스는 질문을 받지도 저장하지도 보내지도 않는다.
 * 사이트를 멈추지 않고 판정을 통과한 것부터 하나씩 여는 근거다. 업체는 이 컴퓨터 안의 가짜다
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, NotStartedDbTest.Config.class})
class NotStartedDbTest {

    private static final List<String> BODIES = new CopyOnWriteArrayList<>();
    private static final HttpServer VENDOR = vendor();
    private static final Path PHOTOS = photos();

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock notStartedClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
    }

    @DynamicPropertySource
    static void everySwitchOn(DynamicPropertyRegistry r) {
        Map.ofEntries(Map.entry("shop.ai.model.mode", "ANTHROPIC"), Map.entry("shop.ai.model.paid-enabled", "true"), Map.entry("shop.ai.model.api-key", "not-a-key"), Map.entry("shop.ai.model.base-url", "http://127.0.0.1:" + VENDOR.getAddress().getPort()),
                Map.entry("shop.ai.customer-open", "true"), Map.entry("shop.ai.photo-open", "true"), Map.entry("shop.ai.photo-external-enabled", "true"), Map.entry("shop.ai.product-photos", PHOTOS.toString()),
                Map.entry("shop.ai.security-open", "true"), Map.entry("shop.ai.size-typed", "true"), Map.entry("shop.ai.model-note", String.join(",", com.shop.ai.agent.NoteServices.KNOWN)), Map.entry("shop.ai.hidden-chats", "VIRTUAL_CUSTOMER")).forEach((k, v) -> r.add(k, () -> v));
    }

    private static HttpServer vendor() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            s.createContext("/", x -> {
                BODIES.add(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] b = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\",\"stop_reason\":\"end_turn\",\"content\":[{\"type\":\"text\",\"text\":\"{}\"}],\"usage\":{\"input_tokens\":10,\"output_tokens\":10}}".getBytes(StandardCharsets.UTF_8);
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

    private static byte[] jpeg() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(new BufferedImage(320, 320, BufferedImage.TYPE_INT_RGB), "jpg", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static Path photos() {
        try {
            Path d = Files.createTempDirectory("not-started-photos");
            Files.write(d.resolve("one.jpg"), jpeg());
            return d;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void stop() throws IOException {
        VENDOR.stop(0);
        Files.deleteIfExists(PHOTOS.resolve("one.jpg"));
        Files.deleteIfExists(PHOTOS);
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiServiceStatus status;
    @Autowired AiEngine engine;
    @Autowired JdbcTemplate jdbc;

    private int n;

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 이 도우미에게 할 수 있는 보통의 질문 */
    private Start question(String agent, String style) {
        return switch (agent) {
            case "IMAGE_PRODUCT_FINDER" -> new Start(agent, null, "", new Context("IMAGE_SEARCH", null), Base64.getEncoder().encodeToString(jpeg()), null, null, null, true);
            case "AD_LABEL_REVIEW", "AD_LABEL_ASK" -> new Start(agent, null, "이 상품의 할인 표시에 걸리는 것이 있나요?", new Context("STYLE_DETAIL", style));
            case "PRODUCT_FINDER", "STYLIST" -> new Start(agent, null, "Show me a black coat.", new Context(null, null));
            case "VOICE_SHOPPING" -> new Start(agent, null, "검은색 코트 보여 줘", new Context(null, null));
            default -> new Start(agent, null, "지금 볼 것을 알려 줘", new Context(null, null));
        };
    }

    private String refusal(AiSubject who, Start q) {
        try {
            as(who, () -> runs.accept(who, SalesChannel.PC, "not-started-" + ++n, q));
            return "받음";
        } catch (BusinessException e) {
            return String.valueOf(e.code());
        }
    }

    @Test
    @DisplayName("스위치를 모두 켜도 사용 시작을 하지 않은 서비스는 모든 질문을 거절한다: 저장 0건, 업체로 나간 글 0건. 하나를 시작하면 그것만 열린다")
    void nothingBeforeStart() {
        AiSubject.Member me = new AiSubject.Member(1, jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class));
        LocalDateTime now = LocalDateTime.of(2026, 12, 6, 12, 0);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", now.minusDays(1));
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (1, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", now.minusHours(1), now.plusHours(8), now.minusMinutes(5), now.minusHours(1));
        AiSubject.Admin root = new AiSubject.Admin(1, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1", Long.class));
        String style = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE FIRST_DISPLAYED_AT IS NOT NULL AND SALE_STATUS_CD='ON_SALE' ORDER BY STYLE_ID LIMIT 1", String.class);
        List<String> agents = new ArrayList<>(engine.definitions().keySet());
        assertThat(agents).contains("SECURITY_ANALYST", "IMAGE_PRODUCT_FINDER", "SIZE_HELPER", "STYLIST", "OPERATIONS_MEETING", "AD_LABEL_REVIEW").doesNotContain("VIRTUAL_CUSTOMER");
        agents.add("AD_LABEL_ASK");

        assertThat(status.read().services()).filteredOn(s -> agents.contains(s.agentCd())).as("관리자 화면도 닫혔다고 말한다").allSatisfy(s -> {
            assertThat(s.running()).as(s.agentCd()).isFalse();
            assertThat(s.reasons()).as(s.agentCd() + ": 막는 것은 사용 시작뿐이다").containsExactly("VERSION_NOT_STARTED");
        });
        for (String a : agents) {
            if (a.equals("SIZE_HELPER")) continue;   // 이 길로는 원래 글을 받지 않는다. 아래의 두 길로 묻는다
            AiSubject who = AiServiceStatus.CUSTOMER.contains(a) ? me : root;
            assertThat(refusal(who, question(a, style))).as(a).isEqualTo(String.valueOf(ErrorCode.AI_UNAVAILABLE));
        }
        for (String topic : engine.definitions().get("SIZE_HELPER").topics().keySet())
            assertThat(refused(() -> runs.ask(me, SalesChannel.PC, "not-started-topic-" + topic, "SIZE_HELPER", style, topic))).as("사이즈의 정해 둔 물음").isEqualTo(String.valueOf(ErrorCode.AI_UNAVAILABLE));
        assertThat(refused(() -> runs.askSize(me, SalesChannel.PC, "not-started-size", style, null, List.of(com.shop.ai.size.SizeTopics.Topic.DETAILS)))).as("사이즈의 글에서 고른 주제").isEqualTo(String.valueOf(ErrorCode.AI_UNAVAILABLE));
        assertThat(jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM SYS_AI_RUN WHERE CREATED_AT IS NOT NULL AND REQUEST_KEY_VAL LIKE 'not-started%')", Integer.class)).as("질문을 저장하지 않는다").isZero();
        assertThat(BODIES).as("업체로 나간 글").isEmpty();

        as(root, () -> {
            for (AiRows.Version v : versions.list(1)) if (v.aiAgentCd.equals("PRODUCT_FINDER") && v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions());
            return null;
        });
        assertThat(status.read().services()).filteredOn(AiServiceStatus.One::running).as("켠 것만 열린다. 서버를 다시 켜지 않는다").extracting(AiServiceStatus.One::agentCd).containsExactly("PRODUCT_FINDER");
        assertThat(refusal(me, question("STYLIST", style))).isEqualTo(String.valueOf(ErrorCode.AI_UNAVAILABLE));
        assertThat(BODIES).isEmpty();
        assertThat(refusal(me, question("PRODUCT_FINDER", style))).isEqualTo("받음");
        AiHostileBase.waitUntil(() -> !BODIES.isEmpty());   // 시작하기 전에도 도는 실행은 0이라, 업체에 닿은 것을 기다린다. 닿지 않으면 아래에서 떨어진다
        assertThat(BODIES).as("시작한 것은 업체로 나간다: 앞의 0건은 가짜 업체가 끊겨서가 아니다").isNotEmpty();
    }

    private static String refused(Runnable r) {
        try {
            r.run();
            return "받음";
        } catch (BusinessException e) {
            return String.valueOf(e.code());
        }
    }
}
