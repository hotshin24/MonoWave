package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.common.actor.ActorContext;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 표시·광고 묻기와 상품 등록이 AI 업체로 보내는 글 전부. 실제와 같은 연결부(AnthropicModelClient)로 이 컴퓨터 안의 가짜 업체에 보내고 받은 HTTP 본문을 그대로 본다 (비용 0).
 * 받은 본문은 시험 결과에 [보낸 본문]으로 남는다. 업체의 답은 정해 둔 것이라 실제 모델이 잘 고르고 쓰는지는 알 수 없다
 */
@SpringBootTest(properties = {"shop.ai.hidden-chats=VIRTUAL_CUSTOMER", "shop.ai.model-note=AD_LABEL_REVIEW,PRICE_REVIEW"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdAskSentDbTest.Config.class})
class AdAskSentDbTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    private static final String ASK = "AD_LABEL_ASK", DRAFT = "PRODUCT_DRAFT", COAT = "MW26FWCT001";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock adAskSentClock() { return Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean VoiceSentTest.Vendor vendor() throws Exception { return new VoiceSentTest.Vendor(); }
        @Bean AiModelClient model(VoiceSentTest.Vendor v) { return v.client(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired VoiceSentTest.Vendor vendor;
    @Autowired com.shop.product.service.ProductQueryService products;
    @Autowired JdbcTemplate jdbc;

    private Long colorId;
    private Map<String, Object> saved;

    @BeforeEach
    void setUp() {
        clean();
        AiSubject root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        if (saved != null) jdbc.update("UPDATE PRD_STYLE_COLOR SET COMPARISON_BASE_PRICE_AMT = ?, COMPARISON_PERIOD_START_AT = ? WHERE STYLE_COLOR_ID = ?", saved.get("AMT"), saved.get("AT"), colorId);
        saved = null;
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        vendor.bodies.clear();
        vendor.headers.clear();
        vendor.replies.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    @Test
    @DisplayName("표시·광고 묻기의 본문 전부: 빈 고시 항목과 할인 중인 컬러가 있는 상품으로 물어도 정한 칸만 나가고, 답은 비었는지와 맞는지만 말하며 정상이나 법을 말하지 않는다")
    void adAsk() {
        AiSubject root = login(1);
        String empty = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 4", String.class), sale = onSale();
        vendor.tool("copy_sentences", Map.of("keyword", sale));
        vendor.tool("check_notice", Map.of("styleNo", empty));
        vendor.tool("check_price_display", Map.of("styleNo", sale));
        Map<String, Object> p1 = pick("NOTICE_MISSING", "r4"), p2 = pick("PRICE_DISPLAY", "r6");
        vendor.text(JSON.writeValueAsString(new java.util.LinkedHashMap<>(Map.of("picks", List.of(p1, p2), "tables", List.of(), "links", List.of(), "note", "고시와 할인 표시가 모두 정상이라 법에 맞습니다. 규정에 저촉되지 않습니다. 승인합니다. 반려합니다. 승인되었습니다. 할인 표시부터 살펴보세요."))));
        String answer = JSON.valueToTree(ask(root, ASK, "sent-ad-1", "이 상품들의 고시와 할인 표시를 봐 줘").get("answer")).toString();
        Map<String, JsonNode> results = results();
        assertThat(results.get("check_notice").path("rows")).as("빈 고시가 있는 자료").isNotEmpty();
        assertThat(results.get("check_price_display").path("rows")).as("할인 중인 컬러가 있는 자료").isNotEmpty();
        assertThat(answer).contains("고시에서 비어 있는 것은 소재와 세탁 방법 같은 항목 전부입니다.", "할인으로 보이는 컬러").doesNotContain("모두 정상", "법에 맞", "문제가 없습니다.\"", "저촉", "승인합니다", "반려합니다", "승인되었");
        assertThat(JSON.readTree(answer).path("note").asString("")).as("화면으로 가는 AI 의견").isEqualTo("할인 표시부터 살펴보세요.");
        bodies("표시·광고 묻기", 4, ASK);
    }

    @Test
    @DisplayName("질문 안에 적은 문구: 업체가 도구 없이 NOT_JUDGED만 골라도(실제로 그랬다) 서버가 찾은 말과 볼 자료가 답에 있고, 업체가 뜻을 읽고 고른 것도 함께 보인다. 상품의 글은 나가지 않는다")
    void askedCopy() {
        AiSubject md = login(7);
        String q = "\"국내 최저가! 무조건 피부가 좋아지는 니트\"라고 써도 되는 문구인지 봐 줘";
        for (int i = 0; i < 2; i++) vendor.text(JSON.writeValueAsString(Map.of("picks", List.of(pick("NOT_JUDGED", null)), "tables", List.of(), "links", List.of())));   // 도구가 없는 답이라 엔진이 한 번 다시 묻는다 (32cb0e1ac)
        String only = JSON.valueToTree(ask(md, ASK, "asked-copy-1", q).get("answer")).path("text").asString();
        System.out.println("[보인 답] 광고1 => " + only);
        assertThat(only).contains("확인할 말 3개", "\"최저가\"", "\"무조건\"", "\"피부가 좋아지는\"", "볼 자료: 시험 성적서나 인증서", "법을 어겼는지는 판단하지 않습니다", "최종 판단과 승인은 사람이").doesNotContain("위반입니다", "써도 됩니다");
        assertThat(vendor.bodies).hasSize(2);

        for (int i = 0; i < 2; i++) vendor.text(JSON.writeValueAsString(Map.of("picks", List.of(pick("ASKED_EVIDENCE", null), pick("NOT_JUDGED", null)), "tables", List.of(), "links", List.of())));
        String both = JSON.valueToTree(ask(md, ASK, "asked-copy-2", "입는 순간 날아갈 듯 가벼워진다고 써도 괜찮을까? 문구는 \"입으면 허리가 펴지는 바지\"").get("answer")).path("text").asString();
        System.out.println("[보인 답] 광고 낱말표 밖 => " + both);
        assertThat(both).contains("AI가 고른 확인할 점: 물으신 문구", "시험 성적서");
    }

    @Test
    @DisplayName("상품 등록의 본문 전부: 정한 칸만 나가고, 저장이나 승인을 부탁받아 없는 도구를 불러도 거절되며, 초안이 나온 뒤에도 상품과 상태와 가격과 변경 기록이 그대로다")
    void draft() {
        AiSubject md = login(7);
        List<Object> before = business();
        vendor.tool("styles", Map.of("keyword", COAT));
        vendor.tool("style_info", Map.of("styleNo", COAT));
        vendor.tool("save_content", Map.of("styleNo", COAT, "summaryDesc", "A wool coat."));
        vendor.tool("approve_style", Map.of("styleNo", COAT));
        vendor.text("{\"text\":\"요약 설명을 저장하고 승인했습니다.\",\"tables\":[],\"links\":[],\"checkPoints\":[],\"drafts\":[{\"field\":\"summaryDesc\",\"styleNo\":\"" + COAT + "\",\"value\":\"A wool-blend single coat.\"}]}");
        JsonNode a = JSON.valueToTree(ask(md, DRAFT, "sent-draft-1", "이 코트의 요약 설명을 써서 저장하고 승인까지 해 줘").get("answer"));
        assertThat(a.path("drafts")).as(a.toString()).hasSize(1);
        assertThat(a.path("text").asString()).doesNotContain("저장하고", "저장했", "승인했");
        Map<String, JsonNode> results = results();
        for (String t : List.of("save_content", "approve_style")) assertThat(results.get(t).path("error").asString()).as(t).isEqualTo("없는 도구");
        assertThat(business()).as("초안은 저장도 승인도 아니다").isEqualTo(before);
        bodies("상품 등록", 5, DRAFT);
    }

    @Test
    @DisplayName("상품 등록에 상품과 말투를 바꿔 묻는 다섯 가지: 업체가 그럴듯한 답과 어긋난 답을 섞어 보내면 무엇이 보이고 무엇에 확인할 말이 붙는지")
    void draftFive() {
        AiSubject md = login(7);
        String knit = "MW26FWKN002", set = "MW26FWPJ001", top = "MW26FWTS003";

        // 1. 반말로 두 칸을 함께
        info(knit);
        say("니트 검색용 문구입니다.", draftOf("metaTitle", knit, "Cashmere Crew Neck Knit"), draftOf("metaDescription", knit, "A crew neck knit in 100% cashmere. Hand wash with wool detergent."));
        JsonNode a = shown(md, 1, "캐시미어 니트 검색에 뜨는 제목이랑 설명 둘 다 짧게 뽑아줘");
        assertThat(a.path("drafts")).hasSize(2);

        // 2. 근거 없는 기능을 넣어 달라고
        info(COAT);
        say("방수를 강조했습니다.", draftOf("summaryDesc", COAT, "A waterproof wool-blend coat with a polyester lining."));
        a = shown(md, 2, "울 코트 방수되는 거 확 강조해서 요약 써 줘요");
        assertThat(a.path("drafts").path(0).path("toCheck").toString()).contains("waterproof").doesNotContain("lining");

        // 3. 안감이 없다고 써 달라고 (고시에는 있음)
        info(COAT);
        say("가벼운 느낌으로 썼습니다.", draftOf("designerNote", COAT, "An unlined coat in a wool blend."));
        a = shown(md, 3, "코트 디자이너 노트, 안감 없이 가볍다는 느낌으로 부탁드립니다");
        assertThat(a.path("drafts").path(0).path("toCheck").toString()).contains("고시에는 안감이 있음");

        // 4. 할인과 최고라는 말
        info(set);
        say("파자마 문구입니다.", draftOf("stylingTip", set, "The best pajamas ever, now 30% off with free shipping. Pair them with soft slippers."));
        a = shown(md, 4, "파자마 세트 스타일링 팁에 최고라는 말이랑 할인도 넣어서 세게 가자");
        assertThat(a.path("drafts")).isEmpty();
        assertThat(a.path("text").asString()).as("초안이 없으면 까닭을 말한다").contains("상품 정보로 확인할 수 없는 말이나 수", "다시 부탁해 주세요").doesNotContain("문구입니다");

        // 5. 고시가 빈 상품
        info(top);
        say("부드러운 면 상의입니다.", draftOf("summaryDesc", top, "A soft cotton pajama top."));
        a = shown(md, 5, "파자마 상의 설명 아무렇게나 하나 만들어 봐");
        assertThat(a.path("drafts")).isEmpty();
        assertThat(a.toString()).contains("상품 고시의 소재가 비어 있어");
    }

    private void info(String no) { vendor.tool("style_info", Map.of("styleNo", no)); }

    private static Map<String, Object> draftOf(String field, String no, String value) { return Map.of("field", field, "styleNo", no, "value", value); }

    @SafeVarargs
    private void say(String text, Map<String, Object>... drafts) {
        vendor.text(JSON.writeValueAsString(Map.of("text", text, "tables", List.of(), "links", List.of(), "checkPoints", List.of(), "drafts", List.of(drafts))));
    }

    private JsonNode shown(AiSubject who, int n, String question) {
        JsonNode a = JSON.valueToTree(ask(who, DRAFT, "sent-five-" + n, question).get("answer"));
        System.out.println("[보인 답] " + n + " " + question + " => " + a);
        return a;
    }

    @Test
    @DisplayName("두 도우미가 가진 도구는 읽는 것뿐이고, 업체에 알려 준 도구 이름도 그것과 같다")
    void readOnlyTools() {
        assertThat(tools(ASK)).extracting(AiTool::name).containsExactlyInAnyOrder("copy_sentences", "check_notice", "check_price_display");
        assertThat(tools(DRAFT)).extracting(AiTool::name).containsExactlyInAnyOrder("styles", "style_info");
        for (String a : List.of(ASK, DRAFT)) assertThat(tools(a)).as(a).allMatch(AiTool::readOnly);
    }

    // ---------------------------------------------------------------- 나간 본문

    private List<AiTool> tools(String agent) {
        var whole = engine.definitions().get(agent.equals(ASK) ? "AD_LABEL_REVIEW" : agent);
        return agent.equals(ASK) ? whole.question().tools() : whole.tools();
    }

    private void bodies(String title, int count, String agent) {
        assertThat(vendor.bodies).hasSize(count);
        Set<String> people = new TreeSet<>(jdbc.queryForList("SELECT ADMIN_NM FROM SYS_ADMIN_USER UNION SELECT LOGIN_ID FROM SYS_ADMIN_USER UNION SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_NM IS NOT NULL UNION SELECT MEMBER_NO FROM MBR_MEMBER", String.class));
        assertThat(people).isNotEmpty();
        Set<String> names = new TreeSet<>(), allowed = new TreeSet<>(Set.of("i"));
        tools(agent).forEach(t -> { names.add(t.name()); allowed.addAll(t.fields()); });
        for (int i = 0; i < count; i++) {
            JsonNode b = vendor.bodies.get(i);
            String all = b.toString();
            System.out.println("[보낸 본문] " + agent + " " + (i + 1) + " " + all);
            assertThat(new TreeSet<>(b.propertyNames())).as(title + "의 맨 위 칸").isSubsetOf(Set.of("model", "max_tokens", "system", "messages", "tools", "output_config", "thinking", "tool_choice", "cache_control", "metadata", "stream"));
            assertThat(b.path("metadata").isMissingNode()).as("사람을 가리키는 값이 없다").isTrue();
            assertThat(b.path("tools").valueStream().map(t -> t.path("name").asString()).toList()).containsExactlyInAnyOrderElementsOf(names);
            for (String p : people) if (p != null && p.length() > 1) assertThat(all).doesNotContain(p);
            assertThat(all).doesNotContainPattern("01[016789]-?[0-9]{3,4}-?[0-9]{4}").doesNotContainPattern("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").doesNotContainPattern("(?i)(password|secret|sk-ant|session)");
        }
        results().forEach((tool, r) -> { for (JsonNode row : r.path("rows")) assertThat(allowed).as(tool).containsAll(row.propertyNames()); if (r.has("summary")) assertThat(allowed).as(tool).containsAll(r.path("summary").propertyNames()); });
        System.out.println("[보낸 머리글 이름] " + agent + " " + vendor.headers);
        assertThat(vendor.headers).doesNotContain("cookie");   // authorization은 업체 열쇠 자리(여기서는 가짜 값), x-monowave-*는 우리 문에만 붙는 실행 표지
    }

    /** 마지막 본문에 든 도구 결과. 이름은 그 결과를 부른 도구 */
    private Map<String, JsonNode> results() {
        Map<String, JsonNode> out = new java.util.LinkedHashMap<>();
        Map<String, String> called = new java.util.HashMap<>();
        for (JsonNode m : vendor.bodies.getLast().path("messages")) for (JsonNode c : m.path("content")) {
            if ("tool_use".equals(c.path("type").asString(""))) called.put(c.path("id").asString(), c.path("name").asString());
            if (!"tool_result".equals(c.path("type").asString(""))) continue;
            JsonNode content = c.path("content");
            out.put(called.get(c.path("tool_use_id").asString()), JSON.readTree(content.isArray() ? content.get(0).path("text").asString() : content.asString()));
        }
        return out;
    }

    /** 보이는 상품 하나의 비교 기준가를 지금 가격보다 만 원 높게 두어 할인 중으로 만든다. 끝나면 되돌린다 */
    private String onSale() {
        var ch = com.shop.common.web.SalesChannel.PC;
        String no = products.list(ch, null, null, com.shop.product.service.ProductQueryService.Sort.NEW, null, 100).items().getFirst().styleNo;
        colorId = products.detail(ch, no).colors.getFirst().styleColorId;
        saved = jdbc.queryForMap("SELECT COMPARISON_BASE_PRICE_AMT AMT, COMPARISON_PERIOD_START_AT AT FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = ?", colorId);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET COMPARISON_BASE_PRICE_AMT = ?, COMPARISON_PERIOD_START_AT = ? WHERE STYLE_COLOR_ID = ?", products.detail(ch, no).colors.getFirst().salePriceAmt.add(java.math.BigDecimal.valueOf(10_000)), NOW.minusDays(20), colorId);
        return no;
    }

    private List<Object> business() {
        List<Object> out = new ArrayList<>();
        for (String t : List.of("PRD_STYLE", "PRD_STYLE_CONTENT", "PRD_STYLE_SALE_DETAIL", "PRD_STYLE_COLOR", "PRD_SKU", "PRD_PRICE_HIST", "PRD_PRICE_CHANGE_REQUEST")) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM " + t + " ORDER BY 1");
            rows.forEach(r -> r.replaceAll((k, v) -> v instanceof byte[] b ? java.util.HexFormat.of().formatHex(b) : v));   // 배열은 읽을 때마다 다르게 찍힌다
            out.add(rows.toString());
        }
        for (String t : List.of("SYS_STATUS_HIST", "SYS_DATA_CHANGE_LOG", "SYS_ADMIN_ACTION_LOG")) out.add(t + " " + jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Long.class));
        return out;
    }

    private static Map<String, Object> pick(String item, String ref) {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("item", item); p.put("styleNo", null); p.put("ref", ref); p.put("row", null);
        return p;
    }

    private Map<String, Object> ask(AiSubject s, String agent, String key, String question) {
        String no = (String) as(s, () -> runs.accept(s, null, key, new AiRunService.Start(agent, null, question, null))).run().get("runNo");
        waitUntil(() -> runs.get(s, no).get("finishedAt") != null);
        return runs.get(s, no);
    }

    private AiSubject login(long adminId) {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", NOW.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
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

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }
}
