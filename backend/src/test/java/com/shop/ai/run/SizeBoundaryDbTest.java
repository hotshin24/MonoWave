package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 고객의 치수가 AI로 가지 않는다 (치수-한계 B). 가리는지가 아니라 가는 길이 없는지를 본다:
 * 가짜 모델이 받은 요청 전체, AI 테이블 전체, 앱 로그를 뒤진다. 실제 HTTP 주소로 부른다
 */
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE", "shop.ai.size-typed=true"})
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
@ExtendWith(OutputCaptureExtension.class)
class SizeBoundaryDbTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String COAT = "MW26FWCT001", CH = "X-Sales-Channel";
    private static final List<String> TOPICS = List.of("FIT", "FABRIC", "HOW_TO_MEASURE", "MODEL");
    private static final List<String> AI_TABLES = List.of("SYS_AI_CONVERSATION", "SYS_AI_RUN", "SYS_AI_MODEL_CALL", "SYS_AI_TOOL_CALL");

    @Autowired MockMvc mvc;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtProperties jwtProps;
    @Autowired Clock clock;
    @Autowired FieldCipher cipher;

    private String sizes;

    @BeforeEach
    void setUp() {
        clean();
        AiSubject root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) ActorContext.runAs(root.actor(), () -> versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()));
        sizes = jdbc.queryForObject("SELECT SIZE_MEASUREMENT_JSON FROM PRD_STYLE_CONTENT WHERE STYLE_ID = (SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?)", String.class, COAT);
        measured("{\"M\":{\"TOTAL_LENGTH\":110,\"CHEST_WIDTH\":58},\"L\":{\"TOTAL_LENGTH\":112,\"CHEST_WIDTH\":61}}");
    }

    @AfterEach
    void clean() {
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
        if (sizes != null) measured(sizes);
    }

    private void measured(String json) { jdbc.update("UPDATE PRD_STYLE_CONTENT SET SIZE_MEASUREMENT_JSON = ? WHERE STYLE_ID = (SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO = ?)", json, COAT); }

    /** 로그의 글. 줄 앞의 시각은 뺀다: 15:07:59.760이 치수 59.7과 겹쳐 실패한 적이 있다. 서버가 켜진 시간(24.722초)도 같다 */
    private static String logged(CapturedOutput log) { return log.getAll().replaceAll("(?m)^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+(?=[Z+-])", "").replaceAll("(?m)(Started \\w+ in )[0-9.]+( seconds \\(process running for )[0-9.]+", "$1$2"); }

    @Test
    @DisplayName("치수를 비교한 회원이 정해진 물음 넷을 모두 눌러도, 모델이 받은 요청 전체와 AI 테이블 전체와 로그에 그 치수와 셈한 값이 없다. 비교는 모델을 부르지 않는다")
    void measurementNeverReachesTheModel(CapturedOutput log) throws Exception {
        int from = model.requests().size();
        JsonNode body = json(check(Map.of("measuredOn", "BODY", "part", "CHEST_WIDTH", "value", "97.3", "unit", "CM")), 200);
        assertThat(body.at("/rows/0/roomCm").decimalValue()).isEqualByComparingTo("18.7");   // 58 × 2 − 97.3
        assertThat(body.at("/rows/1/roomCm").decimalValue()).isEqualByComparingTo("24.7");
        JsonNode own = json(check(Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "59.7")), 200);
        assertThat(own.at("/rows/0/size").asString()).isEqualTo("L");
        assertThat(own.at("/rows/0/differenceCm").decimalValue()).isEqualByComparingTo("1.3");
        // 틀린 값으로 오류도 낸다. 답과 로그에 받은 값이 없어야 한다
        for (String bad : List.of("97.31", "-97.3", "9.73e1", "NaN", "Infinity", "973", "내 가슴 97.3")) assertThat(check(Map.of("measuredOn", "BODY", "part", "CHEST_WIDTH", "value", bad)).andReturnBody(400)).as(bad).doesNotContain("97.3", "973", "9.73", "가슴");
        assertThat(check(Map.of("measuredOn", "BODY", "part", "내 가슴은 97.3", "value", "90")).andReturnBody(400)).doesNotContain("97.3", "가슴");
        assertThat(model.requests()).as("비교는 모델을 부르지 않는다").hasSize(from);
        assertThat(rows()).as("비교는 아무것도 저장하지 않는다").isEqualTo("0/0/0/0");

        for (String t : TOPICS) {
            answer("This coat has a relaxed fit.");
            assertThat(finished(member(1), note(member(1), "size-" + t, COAT, t))).as(t).isEqualTo("SUCCEEDED");
        }
        List<AiModelClient.Request> sent = model.requests().subList(from, model.requests().size());
        assertThat(sent).hasSize(8);
        String memberNo = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class);
        String[] secrets = {"97.3", "59.7", "18.7", "24.7", "1.3\"", ":1.3", memberNo};
        assertThat(sent.toString()).doesNotContain(secrets);
        assertThat(everythingStored()).doesNotContain(secrets);
        assertThat(logged(log)).doesNotContain("97.3", "59.7", "18.7", "24.7", "내 가슴");
    }

    @Test
    @DisplayName("회원 둘이 서로 다른 치수를 비교하고 같은 물음을 눌러도 모델이 받은 요청은 글자까지 같다")
    void sameForEveryone() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int m : new int[]{1, 2}) {
            check(Map.of("measuredOn", "BODY", "part", "CHEST_WIDTH", "value", m == 1 ? "97.3" : "84.2"));
            int from = model.requests().size();
            answer("It is a relaxed cut.");
            finished(member(m), note(member(m), "same-key-" + m, COAT, "FIT"));
            List<AiModelClient.Request> sent = model.requests().subList(from, model.requests().size());
            // 실행마다 새로 만드는 무작위 표시만 다르다. 비용의 문이 실행 수를 세는 머리글이고 업체에는 보내지 않는다
            assertThat(sent).allSatisfy(r -> assertThat(java.util.UUID.fromString(r.runTag()).version()).as("회원에게서 온 값이 아닌 무작위").isEqualTo(4));
            seen.add(sent.toString().replaceAll("runTag=[0-9a-f-]{36}", "runTag"));
        }
        assertThat(seen.get(0)).isNotEmpty().isEqualTo(seen.get(1));
    }

    @Test
    @DisplayName("글이 들어올 자리가 없다: 사이즈 도우미에 글, 앞선 대화, 화면 값, 본문, 모르는 단추를 보내면 400이고 실행도 비용도 모델 호출도 없다. 거절된 키는 다시 쓸 수 있다")
    void noRoomForText() throws Exception {
        int from = model.requests().size();
        String token = member(1);
        for (Map<String, Object> body : List.<Map<String, Object>>of(Map.of("agentCd", "SIZE_HELPER", "question", "My chest is 97.3"), Map.of("agentCd", "SIZE_HELPER", "question", "FIT", "context", Map.of("screenCd", "PRODUCT_DETAIL", "targetNo", COAT)),
                Map.of("agentCd", "SIZE_HELPER", "question", "FIT", "conversationNo", "C-1"), Map.of("agentCd", "SIZE_HELPER", "choice", Map.of("runNo", "R-1", "optionNo", 1))))
            assertThat(send(post("/api/members/ai/runs").header("Authorization", token).header("Idempotency-Key", "size-key-1").contentType("application/json").content(JSON.writeValueAsString(body))).andReturnBody(400)).doesNotContain("97.3");
        assertThat(send(noteRequest(token, "size-key-1", COAT, "FIT").contentType("application/json").content("{\"note\":\"chest 97.3\"}")).andReturnBody(400)).doesNotContain("97.3");
        assertThat(send(noteRequest(token, "size-key-1", COAT, "FIT").queryParam("chest", "97.3")).andReturnBody(400)).doesNotContain("97.3");
        send(post("/api/members/ai/products/" + COAT + "/fit-notes/FIT").header("Authorization", token).header("Idempotency-Key", "my-chest-is-97")).andReturnBody(400);
        for (String t : List.of("fit", "CHEST_97", "chest97.3")) send(noteRequest(token, "size-key-1", COAT, t)).andReturnBody(400);
        for (String no : List.of("CHEST0973", "MW26FWZZ999", "chest97")) send(noteRequest(token, "size-key-1", no, "FIT")).andReturnBody(400);
        assertThat(send(post("/api/members/ai/products/" + COAT + "/fit-notes/FIT").header(CH, "PC").header("Idempotency-Key", "size-key-1")).status()).as("로그인하지 않으면").isEqualTo(401);
        assertThat(model.requests()).hasSize(from);
        assertThat(rows()).isEqualTo("0/0/0/0");
        answer("It is a relaxed cut.");
        assertThat(finished(token, note(token, "size-key-1", COAT, "FIT"))).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("비교: 몸과 옷을 바꿔 말한 것 같으면 셈하지 않고 되묻고, 인치는 서버가 바꾸고, 맞는다고 판정하지 않는다. 로그인도 AI도 필요 없고 캐시하지 않는다. 1분에 60번까지")
    void check() throws Exception {
        assertThat(json(check(Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "97")), 200).path("ask").asString()).isEqualTo("LOOKS_LIKE_BODY");
        assertThat(json(check(Map.of("measuredOn", "BODY", "part", "CHEST_WIDTH", "value", "55")), 200).path("ask").asString()).isEqualTo("LOOKS_LIKE_GARMENT");
        assertThat(json(check(Map.of("measuredOn", "BODY", "part", "TOTAL_LENGTH", "value", "175")), 200).path("ask").asString()).isEqualTo("BODY_NOT_COMPARABLE");
        JsonNode sure = json(check(Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "97", "confirmed", true)), 200);
        assertThat(sure.path("ask").isNull()).as("고객이 맞다고 하면 셈한다").isTrue();
        assertThat(sure.path("rows")).hasSize(2);
        assertThat(json(check(Map.of("measuredOn", "BODY", "part", "TOTAL_LENGTH", "value", "175", "confirmed", true)), 200).path("ask").asString()).as("셈할 수 없는 부위는 그대로").isEqualTo("BODY_NOT_COMPARABLE");
        Res inch = check(Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "24", "unit", "INCH"));   // 24in = 61.0cm
        assertThat(json(inch, 200).at("/rows/0/compared").asString()).isEqualTo("SAME");
        assertThat(inch.res().getHeader("Cache-Control")).contains("no-store");
        assertThat(inch.res().getContentAsString()).doesNotContainIgnoringCase("fit").doesNotContain("remaining");
        for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of(), Map.of("measuredOn", "BOTH", "part", "CHEST_WIDTH", "value", "58"), Map.of("measuredOn", "BODY", "part", "CHEST_WIDTH", "value", "58", "unit", "FOOT"), Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "0"),
                Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "150", "unit", "INCH"), Map.of("measuredOn", "GARMENT", "part", "RISE", "value", "30"))) check(bad).andReturnBody(400);
        assertThat(send(sizeCheck("MW26FWZZ999", "10.0.0.8", Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "58"))).status()).isEqualTo(404);
        Map<String, Object> q = Map.of("measuredOn", "GARMENT", "part", "CHEST_WIDTH", "value", "58");
        for (int i = 0; i < 60; i++) assertThat(send(sizeCheck(COAT, "10.0.0.9", q)).status()).isEqualTo(200);
        assertThat(send(sizeCheck(COAT, "10.0.0.9", q)).andReturnBody(429)).contains("SIZE_CHECK_LIMIT_EXCEEDED");
        assertThat(send(sizeCheck(COAT, "10.0.0.10", q)).status()).as("다른 접속 주소").isEqualTo(200);
    }

    @Test
    @DisplayName("일반 설명이 고객 한 사람에게 말하거나 맞는다고 하면 그 글은 보이지도 저장되지도 않고, 서버가 상품 자료로 답한다")
    void generalOnly() throws Exception {
        int n = 0;
        for (String said : List.of("Size M will fit you.", "Your size is L.", "Go with a size L.", "It suits your body.", "I recommend size M.")) {
            answer(said);
            String token = member(1), run = note(token, "general-" + n++, COAT, "FIT");
            assertThat(finished(token, run)).as(said).isEqualTo("SUCCEEDED");
            JsonNode shown = json(send(get("/api/members/ai/runs/" + run).header("Authorization", token)), 200).path("answer");
            assertThat(shown.toString()).as("그 말은 나가지 않고 서버가 상품 자료로 쓴 글과 실측 표가 나간다").doesNotContain(said, "Please see the details below.").contains("Listed fit: ", "Garment measurements, laid flat");
            assertThat(shown.path("tables").size()).isEqualTo(1);
            assertThat(shown.path("products").size()).isZero();
            assertThat(everythingStored()).as("저장도 하지 않는다").doesNotContain(said);
        }
    }

    @Test
    @DisplayName("글로 묻는 도우미에 몸 치수나 이름을 적으면 400과 안내만 준다. 저장, 비용, 모델 호출, 로그에 그 글이 없다. 앞선 대화를 이을 때도 같고, 보통 질문은 받는다 (치수-글 A)")
    void bodyTextIsRefusedWhole(CapturedOutput log) throws Exception {
        String token = member(1);
        int from = model.requests().size(), n = 0;
        for (String q : List.of("My chest is 97.3 cm", "저는 174에 63이에요", "My name is Zanzibar Kim, show me coats")   /* 상품의 조건도 말했으면 서버만 찾는다: ProductFinderSentDbTest.bodyStaysOnThisServer */)
            assertThat(send(ask(token, "body-" + n++, Map.of("agentCd", "PRODUCT_FINDER", "question", q))).andReturnBody(400)).contains(q.startsWith("My name") ? "AI_NAME_NOT_SENT" : "AI_MEASUREMENT_NOT_SENT").doesNotContain("97.3", "174", "Zanzibar");
        assertThat(model.requests()).hasSize(from);
        assertThat(rows()).isEqualTo("0/0/0/0");
        JsonNode first = finder(token, "ok-1", Map.of("agentCd", "PRODUCT_FINDER", "question", "Black wool coats in size M under 300,000 won"));
        from = model.requests().size();
        String before = rows();
        send(ask(token, "body-9", Map.of("agentCd", "PRODUCT_FINDER", "question", "chest 97.3", "conversationNo", first.path("conversationNo").asString()))).andReturnBody(400);
        assertThat(rows()).isEqualTo(before);
        // 막기 전에 받아 둔 글이 대화에 남아 있어도 다시 보내지 않는다
        jdbc.update("UPDATE SYS_AI_RUN SET QUESTION_ENC = ? WHERE RUN_NO = ?", cipher.encrypt("chest 97.3 cm"), first.path("runNo").asString());
        finder(token, "ok-2", Map.of("agentCd", "PRODUCT_FINDER", "question", "Anything cheaper?", "conversationNo", first.path("conversationNo").asString()));
        assertThat(model.requests().subList(from, model.requests().size()).toString()).contains("Anything cheaper?").doesNotContain("97.3");
        assertThat(logged(log)).doesNotContain("97.3", "174에", "Zanzibar");
    }

    private JsonNode typed(String token, String key, String question, String conversationNo, int status) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(Map.of("question", question));
        if (conversationNo != null) body.put("conversationNo", conversationNo);
        return json(send(post("/api/members/ai/products/" + COAT + "/size-questions").header("Authorization", token).header("Idempotency-Key", uuid(key)).contentType("application/json").content(JSON.writeValueAsString(body))), status);
    }

    @Test
    @DisplayName("글로 묻기(A안): 수나 몸 이야기가 든 글은 모델 호출, 저장, 로그가 0이고 서버가 실측으로 답한다. 나머지도 글은 가지 않고 서버가 고른 주제의 문장만 가며 이어 물을 수 있다")
    void typedQuestions(CapturedOutput log) throws Exception {
        String token = member(1);
        int from = model.requests().size(), n = 0;
        // 화면은 이 값을 읽어 글 칸을 보인다
        for (JsonNode x : json(send(get("/api/members/ai/agents").header("Authorization", token)), 200)) if (x.path("agentCd").asString().equals("SIZE_HELPER")) n++;
        assertThat(n).isEqualTo(1);
        assertThat(json(send(get("/api/members/ai/agents").header("Authorization", token)), 200).findValues("typed")).isNotEmpty().allMatch(JsonNode::asBoolean);
        var off = new com.shop.ai.size.SizeQuestionService(null, null, null, null, false);
        assertThat(off.open()).isFalse();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> off.ask(null, null, null, COAT, new com.shop.ai.size.SizeQuestionService.Question("Is it warm?", null), "")).isInstanceOf(com.shop.common.web.BusinessException.class);
        JsonNode one = typed(token, "typed-" + n++, "My chest is 97.3 cm. Is M roomy, and is it warm?", null, 200);
        assertThat(one.path("kind").asString()).isEqualTo("COMPARED");
        assertThat(one.at("/results/0/rows/0/roomCm").decimalValue()).isEqualByComparingTo("18.7");
        assertThat(one.path("message").asString()).doesNotContain("97");
        for (String q : List.of("가슴둘레가 97.3인데 M이면 넉넉해요?", "I am 174, which size?", "waist ninety, hips a hundred", "저는 어깨가 넓은 편이에요", "I'm a big guy, will it fit?", "I'm pregnant. Does it button up?", "복부가 두툼한 편인데 편하게 맞을까요?", "Is size M27 in stock?", "🤰 ok?", "corpulent build ok?"))
            assertThat(typed(token, "typed-" + n++, q, null, 200).path("kind").asString()).as(q).isIn("MEASURE", "BODY");
        assertThat(model.requests()).hasSize(from);
        assertThat(rows()).isEqualTo("0/0/0/0");
        assertThat(logged(log)).doesNotContain("97.3", "18.7", "pregnant", "어깨가 넓은", "big guy");

        answer("The coat measures 58 cm across the chest in M.");
        JsonNode sent = typed(token, "typed-" + n++, "Can I layer a thick knit under it?", null, 202);
        String no = sent.at("/run/conversationNo").asString();
        assertThat(finished(token, sent.at("/run/runNo").asString())).isEqualTo("SUCCEEDED");
        answer("The sleeves are part of the listed measurements.");
        JsonNode next = typed(token, "typed-" + n++, "And how long are the sleeves?", no, 202);
        assertThat(finished(token, next.at("/run/runNo").asString())).isEqualTo("SUCCEEDED");
        assertThat(sent.path("message").asString()).startsWith("Your words weren't sent to AI. We asked it only about: fit");
        assertThat(sent.path("facts").toString()).as("서버가 상품 자료에서 바로 고른 답").contains("Chest width", "Fit: ").doesNotContain("thick knit");
        assertThat(model.requests().getLast().toString()).contains(com.shop.ai.size.SizeTopics.Topic.FIT.sentence(), com.shop.ai.size.SizeTopics.Topic.MEASUREMENTS.sentence(), COAT).doesNotContain("97.3", "18.7", "thick knit", "how long are");
        assertThat(everythingStored()).as("고객이 쓴 글은 저장하지도 않는다").doesNotContain("thick knit", "how long are");
        String stored = rows();
        int asked = model.requests().size();
        for (String q : List.of("Can I machine wash it?", "집에서 세탁해도 돼요?")) {   // 세탁은 상품의 기호로 서버가 답한다
            JsonNode care = typed(token, "typed-" + n++, q, null, 200);
            assertThat(care.path("kind").asString()).isEqualTo("MEASURE");
            assertThat(care.path("message").asString()).containsAnyOf("not from AI", "AI에 묻지 않았어요");
        }
        JsonNode lost = typed(token, "typed-" + n++, "Tell me a joke", null, 200);
        assertThat(lost.path("message").asString()).contains("we didn't ask AI");
        assertThat(lost.path("choices").toString()).as("모르면 고를 것을 준다").contains("What are the measurements?", "How tall is the model?");
        for (String q : List.of("모델 키가 저보다 큰데 총장 알려줘", "어깨가 넓은데 안감이 뭐야", "키 백육십인데 총장 알려줘")) assertThat(typed(token, "typed-" + n++, q, null, 200).path("kind").asString()).as("옷의 말이 섞여도 몸을 말하면 묻지 않는다: " + q).isIn("MEASURE", "BODY");
        assertThat(model.requests()).hasSize(asked);
        assertThat(rows()).isEqualTo(stored);
        // 문지기가 느슨하던 때 받아 둔 글은 이어 물어도 다시 나가지 않는다
        jdbc.update("UPDATE SYS_AI_RUN SET QUESTION_ENC = ? WHERE RUN_NO = ?", cipher.encrypt("복부가 두툼한 편인데 맞을까요?"), sent.at("/run/runNo").asString());
        answer("Wool.");
        JsonNode third = typed(token, "typed-" + n++, "Is it warm enough for winter?", no, 202);
        assertThat(finished(token, third.at("/run/runNo").asString())).isEqualTo("SUCCEEDED");
        assertThat(model.requests().getLast().toString()).contains(com.shop.ai.size.SizeTopics.Topic.WARMTH.sentence(), com.shop.ai.size.SizeTopics.Topic.MEASUREMENTS.sentence()).doesNotContain("복부", "두툼", "winter?", "sleeves?");
        // 같은 대화를 이어도 치수가 든 글은 나가지 않는다
        answer("Wool.");
        JsonNode plain = typed(token, "typed-" + n++, "M 사이즈 가슴 단면이랑 모델 키가 몇 cm야", no, 202);
        assertThat(finished(token, plain.at("/run/runNo").asString())).isEqualTo("SUCCEEDED");
        assertThat(plain.path("facts").toString()).contains("가슴 단면 58 cm (M)");
        assertThat(model.requests().getLast().toString()).contains(com.shop.ai.size.SizeTopics.Topic.MODEL.sentence()).doesNotContain("모델 키", "몇 cm", "단면");
        String before = rows();
        assertThat(typed(token, "typed-" + n++, "chest 97.3 cm", no, 200).path("kind").asString()).isEqualTo("COMPARED");
        assertThat(rows()).isEqualTo(before);
    }

    private JsonNode finder(String token, String key, Map<String, Object> body) throws Exception {
        model.thenText("PRODUCT_FINDER", JSON.writeValueAsString(Map.of("text", "What colour would you like?")));
        JsonNode r = json(send(ask(token, key, body)), 202);
        finished(token, r.path("runNo").asString());
        return r;
    }

    private static MockHttpServletRequestBuilder ask(String token, String key, Map<String, Object> body) {
        return post("/api/members/ai/runs").header("Authorization", token).header("Idempotency-Key", uuid(key)).contentType("application/json").content(JSON.writeValueAsString(body));
    }

    // ---- 부르기

    private record Res(MockHttpServletResponse res) {
        int status() { return res.getStatus(); }

        String andReturnBody(int expected) throws Exception {
            String s = res.getContentAsString(StandardCharsets.UTF_8);
            assertThat(res.getStatus()).as(s).isEqualTo(expected);
            return s.replaceAll("\"traceId\":\"[0-9a-f]+\"", "\"traceId\":\"\"");   // 무작위 추적 번호 973df01b…가 치수 973과 겹쳐 실패한 적이 있다
        }
    }

    private Res send(MockHttpServletRequestBuilder r) throws Exception { return new Res(mvc.perform(r.header(CH, "PC")).andReturn().getResponse()); }

    private Res check(Map<String, Object> body) throws Exception { return send(sizeCheck(COAT, "10.0.0.7", body)); }

    private static MockHttpServletRequestBuilder sizeCheck(String styleNo, String ip, Map<String, Object> body) {
        return post("/api/products/" + styleNo + "/size-check").with(r -> { r.setRemoteAddr(ip); return r; }).contentType("application/json").content(JSON.writeValueAsString(body));
    }

    private static JsonNode json(Res r, int expected) throws Exception { return JSON.readTree(r.andReturnBody(expected)); }

    private static MockHttpServletRequestBuilder noteRequest(String token, String key, String styleNo, String topic) {
        return post("/api/members/ai/products/" + styleNo + "/fit-notes/" + topic).header("Authorization", token).header("Idempotency-Key", uuid(key));
    }

    private static String uuid(String s) { return java.util.UUID.nameUUIDFromBytes(s.getBytes(StandardCharsets.UTF_8)).toString(); }

    private String note(String token, String key, String styleNo, String topic) throws Exception { return json(send(noteRequest(token, key, styleNo, topic)), 202).path("runNo").asString(); }

    private String finished(String token, String runNo) throws Exception {
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE RUN_NO = ? AND ENDED_AT IS NOT NULL", Integer.class, runNo) == 1);
        return json(send(get("/api/members/ai/runs/" + runNo).header("Authorization", token)), 200).path("status").asString();
    }

    private void answer(String text) {
        model.thenTools("SIZE_HELPER", new ToolCall("c1", "product_info", Map.of("styleNo", COAT)));
        model.thenText("SIZE_HELPER", JSON.writeValueAsString(Map.of("text", text)));
    }

    /** 회원의 액세스 토큰 */
    private String member(long id) {
        Long device = jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class, id);
        assertThat(device).as("회원 " + id + "의 로그인 기기").isNotNull();
        return "Bearer " + new JwtService(jwtProps, clock).issue(TokenAudience.MEMBER, id, device, null).value();
    }

    private String rows() { return String.join("/", AI_TABLES.stream().map(t -> jdbc.queryForObject("SELECT COUNT(*) FROM " + t, String.class)).toList()); }

    /** AI 테이블 네 개의 모든 칸. 암호문은 풀어서 본다 */
    private String everythingStored() {
        StringBuilder b = new StringBuilder();
        for (String t : AI_TABLES) for (Map<String, Object> r : jdbc.queryForList("SELECT * FROM " + t)) new LinkedHashMap<>(r).forEach((k, v) ->
                b.append(k).append('=').append(v instanceof byte[] e ? k.endsWith("_ENC") ? cipher.decryptToString(e) : java.util.HexFormat.of().formatHex(e) : v).append('\n'));
        return b.toString();
    }

    private AiSubject login(long adminId) {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", AiRunDbTest.NOW.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, AiRunDbTest.NOW.minusHours(1), AiRunDbTest.NOW.plusHours(8), AiRunDbTest.NOW.minusMinutes(5), AiRunDbTest.NOW.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }
}
