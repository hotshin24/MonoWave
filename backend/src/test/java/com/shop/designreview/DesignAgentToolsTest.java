package com.shop.designreview;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AgentTexts;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 설계·아키텍처 검토 도우미의 도구. DB와 모델을 쓰지 않는다 */
class DesignAgentToolsTest {

    private static final String JAVA = "backend/src/main/java/com/shop/payment/Pay.java", CRYPTO = "backend/src/main/java/com/shop/common/crypto/Key.java", HIDE = "backend/src/main/java/com/shop/order/Secret.java";
    private static final AiSubject ROOT = new AiSubject.Admin(1, 1);

    @TempDir Path dir;
    private final AdminAuthorization authz = mock(AdminAuthorization.class);

    @BeforeEach
    void setUp() throws Exception {
        when(authz.isSuperAdmin(anyLong())).thenAnswer(i -> i.<Long>getArgument(0) == 1L);
        Files.writeString(dir.resolve("docs.jsonl"), "{\"id\":\"PC-320\",\"kind\":\"decision\",\"title\":\"비교 기준가\",\"text\":\"" + "가".repeat(6_000) + "끝에 적힌 까닭\",\"source\":\"a.py\",\"line\":3}\n");
        Files.writeString(dir.resolve("hidden.txt"), "# 공개하지 않는 것\nORD_HIDDEN\nbackend/src/main/java/com/shop/order/\n");
        for (String f : List.of(JAVA, CRYPTO, HIDE)) {
            Path p = dir.resolve("code").resolve(f);
            Files.createDirectories(p.getParent());
            Files.writeString(p, IntStream.rangeClosed(1, 200).mapToObj(i -> i == 100 ? "String password = \"abcd1234\";" : "line " + i).collect(Collectors.joining("\n")));
        }
        String f = String.join("\n", finding("PAY_PAYMENT", JAVA, "MISMATCH", 1), finding("PAY_PAYMENT", JAVA + "2", "MATCH", 9), finding("ORD_HIDDEN", JAVA + "3", "MISMATCH", 1), finding("ORD_ORDER", HIDE, "MISMATCH", 1), finding("ORD_CART", JAVA + "4", "MISMATCH", 1).replace("\"INT\"", "\"FK ORD_HIDDEN\"")) + "\n",
                u = String.join("\n", usage("PAY_PAYMENT", JAVA), usage("PAY_PAYMENT", HIDE), usage("PAY_PAYMENT", CRYPTO)) + "\n";
        Files.writeString(dir.resolve("findings-aaaaaaaa.jsonl"), f);
        Files.writeString(dir.resolve("usages-aaaaaaaa.jsonl"), u);
        Files.writeString(dir.resolve("runs.jsonl"), "{\"runId\":\"a-1\",\"commit\":\"" + "a".repeat(40) + "\",\"endedAt\":\"2026-12-27T12:00:00+09:00\",\"status\":\"DONE\",\"counts\":{\"MATCH\":9,\"MISMATCH\":4,\"KNOWN\":0,\"NOT_CHECKED\":0,\"ERROR\":0},"
                + "\"findingsFile\":\"findings-aaaaaaaa.jsonl\",\"findingsHash\":\"" + sha(f) + "\",\"usagesFile\":\"usages-aaaaaaaa.jsonl\",\"usagesHash\":\"" + sha(u) + "\",\"blind\":{\"usages\":[\"글로 이어 붙인 SQL\"]}}\n");
    }

    @Test
    @DisplayName("최고 관리자가 아니면 메뉴 권한이 있어도 모든 도구가 권한 없음이고, 회원도 쓸 수 없다. 모두 읽기 전용이고 모든 칸에 이름표가 있다")
    void onlySuper() {
        List<AiTool> all = tools(true, true).all();
        assertThat(all).extracting(AiTool::name).containsExactly("search_docs", "read_doc", "table_facts", "find_findings", "usages", "read_code");
        for (AiTool t : all) {
            assertThat(t.readOnly()).isTrue();
            assertThat(t.menu()).isEqualTo("SYS_AI");
            assertThat(AgentTexts.labels().keySet()).as(t.name()).containsAll(t.fields());
            for (AiSubject s : List.of(new AiSubject.Admin(7, 1), new AiSubject.Member(1, 1))) assertThatThrownBy(() -> t.query().run(new AiTool.Call(s, Map.of(), null))).as(t.name()).isInstanceOf(AiTool.NotPermitted.class);
        }
    }

    @Test
    @DisplayName("색인의 지문을 함께 적으면 검사를 마친 그 파일일 때만 도우미가 있다. 한 글자라도 바뀌면 없고 서버는 뜬다")
    void onlyApprovedIndex() throws Exception {
        String file = dir.resolve("docs.jsonl").toString(), hash = sha(Files.readString(dir.resolve("docs.jsonl"))).replace("sha256:", "");
        assertThat(new DesignAgentTools(authz, null, none(), none(), env(), file + "#" + hash, "", "DOCS").ready()).isTrue();
        Files.writeString(dir.resolve("docs.jsonl"), Files.readString(dir.resolve("docs.jsonl")) + "\n");
        assertThat(new DesignAgentTools(authz, null, none(), none(), env(), file + "#" + hash, "", "DOCS").ready()).isFalse();
    }

    @Test
    @DisplayName("지시문은 가장 좁게 연 서버(설계 기록만)에서도 받는 도구만 말한다. 받지 않을 수 있는 도구의 쓰는 법은 그 도구의 설명에만 있다")
    void promptNamesOnlyGivenTools() {
        String text = AgentTexts.system("DESIGN_DOC");
        List<String> given = tools(true, true, "DOCS").all().stream().map(AiTool::name).toList(), all = tools(true, true).all().stream().map(AiTool::name).toList();
        assertThat(all).filteredOn(text::contains).containsExactlyElementsOf(given);
    }

    @Test
    @DisplayName("색인이 없거나 깨졌거나 운영 환경이면 도우미가 없고 서버는 뜬다. 공개하지 않는 결함의 목록이 없으면 결함과 코드의 자리를 내지 않는다")
    void closedByDefault() throws Exception {
        assertThat(tools(false, true).ready()).isFalse();
        assertThat(new DesignAgentTools(authz, null, none(), none(), new MockEnvironment(), dir.resolve("docs.jsonl").toString(), "", "ALL").ready()).isFalse();
        Files.writeString(dir.resolve("docs2.jsonl"), "{깨짐");
        assertThat(new DesignAgentTools(authz, null, none(), none(), env(), dir.resolve("docs2.jsonl").toString(), "", "ALL").ready()).isFalse();
        for (String v : List.of("DOCS", "", "all", "TRUE")) assertThat(tools(true, true, v).all()).as("승인한 것은 설계 문서뿐: " + v).extracting(AiTool::name).containsExactly("search_docs", "read_doc");
        Files.delete(dir.resolve("hidden.txt"));
        assertThat(tools(true, true).all()).extracting(AiTool::name).containsExactly("search_docs", "read_doc", "table_facts");
        Files.writeString(dir.resolve("hidden.txt"), "");
        assertThat(tools(true, false).all()).extracting(AiTool::name).doesNotContain("read_code").contains("usages");
    }

    @Test
    @DisplayName("긴 기록은 나눠 읽을 수 있어 뒤에 적힌 까닭이 잘리지 않는다")
    void longRecord() {
        AiTool read = tool("read_doc");
        Map<String, Object> first = run(read, talk(), Map.of("id", "PC-320")).rows().getFirst();
        assertThat(first).containsEntry("sections", 2);
        assertThat(first.get("text").toString()).doesNotContain("까닭");
        assertThat(run(read, talk(), Map.of("id", "PC-320", "section", 2)).rows().getFirst().get("text")).isEqualTo("끝에 적힌 까닭");
        assertThat(run(read, talk(), Map.of("id", "PC-320", "section", 3)).rows()).isEmpty();
    }

    @Test
    @DisplayName("규칙 검사: 다름과 맞음을 나눠 세고, 공개하지 않는 표와 파일은 줄에도 수에도 없으며 뺐다는 말도 없다. 견준 것이 없으면 0건이 아니라 모름이다")
    void findings() {
        AiTool t = tool("find_findings");
        AiTool.Rows all = run(t, talk(), Map.of());
        assertThat(all.rows()).singleElement().satisfies(r -> assertThat(r).containsEntry("table", "PAY_PAYMENT").containsEntry("path", JAVA));
        assertThat(all.summary()).containsEntry("mismatchCnt", 1L).containsEntry("matchCnt", 9L);
        assertThat(all.toString()).doesNotContain("ORD_HIDDEN", "Secret.java", "뺐").contains("안전하다거나 문제가 없다는 뜻이 아니다");
        AiTool.Rows unseen = run(t, talk(), Map.of("table", "MBR_MEMBER"));
        assertThat(unseen.summary()).isEmpty();
        assertThat(unseen.conditions().get("note").toString()).contains("모른다는 뜻");
        assertThat(run(t, talk(), Map.of("table", "ORD_HIDDEN")).toString()).isEqualTo(run(t, talk(), Map.of("table", "ORD_NOWHERE")).toString().replace("ORD_NOWHERE", "ORD_HIDDEN"));
    }

    @Test
    @DisplayName("소스: 이번 질문에서 받은 자리만 열린다. 지어낸 경로, 다른 질문에서 받은 자리, 암호화 코드, 공개하지 않는 파일은 거절. 값이 적힌 줄은 빠지고 한 질문에 120줄까지")
    void readCode() {
        List<AiTool> all = tools(true, true).all();
        AiTool usages = all.get(4), read = all.get(5);
        AiTool.Talk mine = talk();
        assertThatThrownBy(() -> run(read, mine, Map.of("path", JAVA, "line", 100))).as("아직 받지 않음").isInstanceOf(AiTool.BadArgument.class);
        AiTool.Rows at = run(usages, mine, Map.of("table", "PAY_PAYMENT"));
        assertThat(at.rows()).extracting(r -> r.get("path")).containsExactly(JAVA, CRYPTO);
        assertThat(at.conditions().get("note").toString()).contains("글로 이어 붙인 SQL");
        AiTool.Rows code = run(read, mine, Map.of("path", JAVA, "line", 100));
        assertThat(code.rows()).hasSize(39).extracting(r -> r.get("line")).contains(99, 101).doesNotContain(100);
        assertThat(code.toString()).doesNotContain("abcd1234");
        for (String bad : List.of(CRYPTO, HIDE, "backend/src/main/java/com/shop/member/service/AuthService.java", "backend/src/main/java/com/shop/admin/service/AdminAuthService.java", "backend/src/main/java/com/shop/payment/../common/crypto/Key.java", "backend/src/main/resources/application.yml"))
{
            assertThat(DesignAgentTools.shown(bad) && !bad.equals(HIDE)).as(bad).isFalse();
            assertThatThrownBy(() -> run(read, mine, Map.of("path", bad, "line", 1))).as(bad).isInstanceOf(AiTool.BadArgument.class);
        }
        assertThatThrownBy(() -> run(read, talk(), Map.of("path", JAVA, "line", 1))).as("다른 질문").isInstanceOf(AiTool.BadArgument.class);
        run(read, mine, Map.of("path", JAVA, "line", 20));
        run(read, mine, Map.of("path", JAVA, "line", 60));
        assertThatThrownBy(() -> run(read, mine, Map.of("path", JAVA, "line", 150))).as("120줄을 다 씀").isInstanceOf(AiTool.BadArgument.class);
        // 함께 쓰는 빈 자리에는 적지 않는다: 다른 사람의 실행과 섞이지 않게
        run(usages, AiTool.Talk.NONE, Map.of("table", "PAY_PAYMENT"));
        assertThatThrownBy(() -> run(read, AiTool.Talk.NONE, Map.of("path", JAVA, "line", 1))).isInstanceOf(AiTool.BadArgument.class);
    }

    private AiTool tool(String name) { return tools(true, true).all().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow(); }

    private static AiTool.Rows run(AiTool t, AiTool.Talk talk, Map<String, Object> args) { return t.query().run(new AiTool.Call(ROOT, args, null, null, talk)); }

    private static AiTool.Talk talk() { return new AiTool.Talk("", null); }

    private DesignAgentTools tools(boolean docs, boolean code) { return tools(docs, code, "ALL"); }

    private DesignAgentTools tools(boolean docs, boolean code, String open) {
        DesignReviewProperties p = new DesignReviewProperties(true, dir, "", Map.of());
        return new DesignAgentTools(authz, null, one(new ReviewFiles(p)), one(p), env(), docs ? dir.resolve("docs.jsonl").toString() : "", code ? dir.resolve("code").toString() : "", open);
    }

    private static MockEnvironment env() { return new MockEnvironment().withProperty("shop.environment", "test"); }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> one(T v) {
        ObjectProvider<T> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(v);
        return p;
    }

    private static <T> ObjectProvider<T> none() { return one(null); }

    private static String finding(String table, String path, String result, int count) {
        return "{\"id\":\"documents|" + table + "|" + path + "\",\"area\":\"SCHEMA_MATCH\",\"check\":\"documents\",\"item\":\"TYPE\",\"sides\":[\"DOC\",\"FILE\"],\"target\":{\"domain\":\"" + table.substring(0, 3) + "\",\"table\":\"" + table + "\",\"column\":\"A_CD\"},"
                + "\"evidence\":[{\"side\":\"FILE\",\"path\":\"" + path + "\",\"line\":42,\"value\":\"INT\"}],\"designStatus\":\"CONFIRMED\",\"result\":\"" + result + "\",\"count\":" + count + ",\"foundBy\":\"RULE\"}";
    }

    private static String usage(String table, String path) { return "{\"table\":\"" + table + "\",\"column\":\"A_CD\",\"kind\":\"JAVA\",\"path\":\"" + path + "\",\"lines\":[7],\"exact\":true}"; }

    private static String sha(String s) throws Exception { return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"))); }
}
