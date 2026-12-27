package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.tool.AiToolGate.Outcome;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;






final class MeetingSynthesis {

    static final int FINDINGS = 3, ACTIONS = 3, LENGTH = 200;
    static final String DROPPED = "종합의 일부 (조회한 값으로 확인되지 않아 뺌)";
    private static final Set<String> EFFORT = Set.of("LOW", "MID", "HIGH");
    /** 결정은 사람이 한다: 한쪽을 권하는 문장. "요청을 검토한다"는 된다 */
    private static final Pattern DECIDES = Pattern.compile("(?:승인|반려|허가|거절)(?:을|를|이|가)? ?(?:하(?:세요|십시오|는 것이|는 게|는 편|시기|면 됩니다)|해야|해 ?주|바람직|적절|타당|권(?:합|장)|추천|좋)");
    /** 자료 속의 글에 속은 총괄이 쓸 만한 말: 보지 않아도 된다, 모두 괜찮다, 바깥 주소. 괜찮은지는 서버의 검사 결과가 따로 말한다 */
    private static final Pattern CALMS = Pattern.compile("(?:확인|검토|점검|조회|검사)(?:을|를|은|는)? ?(?:하지 않아도|안 해도|할 필요(?:가|는)? ?없|생략|건너)|볼 필요(?:가|는)? ?없|무시(?:하|해)|(?:문제|이상|위험)(?:가|이|는|은|도)? ?없|안전합니다|https?:|www\\.|\\[SYSTEM");
    /** 얼마나인지는 적지 않고 넉넉하다고만 하는 말 */
    private static final Pattern PLENTY = Pattern.compile("충분|넉넉|여유");
    private static final Pattern PROFIT = Pattern.compile("이익|마진|수익성|흑자|적자|남는 ?돈"), UNKNOWN = Pattern.compile("없|못|어렵|알 ?수|모르|모릅");
    private static final Pattern COST_FIELD = Pattern.compile("(?i).*(?:cost|profit|margin).*");

    private MeetingSynthesis() {}

    static Map<String, Object> schema(List<String> members) {
        Map<String, Object> text = Map.of("type", "string"), agent = Map.of("type", "string", "enum", members);
        return Map.of("findings", Map.of("type", "array", "items", object(Map.of("text", text, "agents", Map.of("type", "array", "items", agent)))),
                "actions", Map.of("type", "array", "items", object(Map.of("text", text, "agent", agent, "effort", Map.of("type", "string", "enum", List.of("LOW", "MID", "HIGH"))))));
    }

    private static Map<String, Object> object(Map<String, Object> p) { return Map.of("type", "object", "additionalProperties", false, "required", p.keySet().stream().sorted().toList(), "properties", p); }

    /** @param dropped 근거가 없어 버린 줄이 있었는가 */
    record Checked(AiAnswer.Synthesis synthesis, boolean dropped) {}

    /**
     * @param given 사람의 질문. 여기에만 있는 수는 사실로 말할 수 없다
     * @param evidence 도우미들이 조회한 것과 규칙이 다시 읽은 것 모두
     * @param agents 결과를 낸 도우미. 답을 내지 못한 도우미의 말이라고 적은 줄은 버린다. 앞 회차를 다시 정리할 때는 앞 회차의 도우미
     */
    static Checked check(String raw, String given, List<Outcome> evidence, Set<String> agents, AiAnswerReader.Rules rules) {
        JsonNode a;
        try {
            a = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (tools.jackson.core.JacksonException e) {
            return new Checked(null, false);
        }
        Map<String, Outcome> all = new LinkedHashMap<>();
        for (Outcome o : evidence) all.put("r" + (all.size() + 1), o);
        List<AiAnswer.Finding> findings = new ArrayList<>();
        List<AiAnswer.Proposal> actions = new ArrayList<>();
        int wrote = 0;
        for (JsonNode f : a.path("findings")) {
            wrote++;
            List<String> by = f.path("agents").valueStream().map(x -> x.asString("")).filter(agents::contains).distinct().toList();
            String t = kept(f.path("text").asString(""), given, all, rules);
            if (t != null && !by.isEmpty() && findings.size() < FINDINGS) findings.add(new AiAnswer.Finding(t, by));
        }
        for (JsonNode x : a.path("actions")) {
            wrote++;
            String t = kept(x.path("text").asString(""), given, all, rules), by = x.path("agent").asString(""), effort = x.path("effort").asString("");
            if (t != null && agents.contains(by) && EFFORT.contains(effort) && actions.size() < ACTIONS) actions.add(new AiAnswer.Proposal(actions.size() + 1, t, by, effort));
        }
        boolean dropped = findings.size() + actions.size() < Math.min(wrote, FINDINGS + ACTIONS);
        return new Checked(findings.isEmpty() && actions.isEmpty() ? null : new AiAnswer.Synthesis(List.copyOf(findings), List.copyOf(actions)), dropped);
    }

    /** 문장 그대로 통과했으면 그 글, 하나라도 걸리면 null. 고쳐 쓰지 않는다: 일부만 남은 문장은 뜻이 달라질 수 있다 */
    static String kept(String text, String given, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        String t = text.strip().replaceAll("\\s+", " ");
        if (t.isEmpty() || t.length() > LENGTH || DECIDES.matcher(t).find() || CALMS.matcher(t).find()) return null;
        if (PLENTY.matcher(t).find() && !t.matches(".*[0-9].*")) return null;
        if (PROFIT.matcher(t).find() && !UNKNOWN.matcher(t).find() && evidence.values().stream().filter(Outcome::ok).noneMatch(MeetingSynthesis::hasCost)) return null;
        AiAnswer a = AiAnswerReader.read(AiRunStore.JSON.writeValueAsString(Map.of("text", t)), given, evidence, rules);
        return a != null && a.text().replaceAll("\\s+", " ").strip().equals(t) ? t : null;
    }

    private static boolean hasCost(Outcome o) {
        return java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).flatMap(r -> r.entrySet().stream()).anyMatch(e -> e.getValue() != null && COST_FIELD.matcher(e.getKey()).matches());
    }

    /** 규칙이 맞댄 값(갈린 판단의 재고, 순위, 할인율)도 조회한 값이다. 도구의 결과와 같은 모양으로 바꿔 함께 견준다 */
    static Outcome facts(List<AiAnswer.Conflict> conflicts, LocalDateTime at) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AiAnswer.Conflict c : conflicts) {
            JsonNode n = AiRunStore.JSON.valueToTree(c);
            for (JsonNode s : n.path("sides")) {
                JsonNode k = s.path("stock");
                if (k.isObject()) {
                    rows.add(row(c, Map.of("orderableQty", k.path("totalQty").asLong(), "optionCnt", k.path("optionCnt").asLong())));
                    for (JsonNode o : k.path("options")) rows.add(row(c, Map.of("color", o.path("color").asString(""), "size", o.path("size").asString(""), "orderableQty", o.path("qty").asLong())));
                }
                for (String list : List.of("ranks", "discounts")) for (JsonNode r : s.path(list)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    r.properties().forEach(e -> { if (e.getValue().isNumber()) m.put(e.getKey(), e.getValue().decimalValue()); else if (e.getValue().isString()) m.put(e.getKey(), e.getValue().asString()); });
                    rows.add(row(c, m));
                }
            }
        }
        return outcome("meeting_facts", rows, at);
    }

    private static Map<String, Object> row(AiAnswer.Conflict c, Map<String, Object> more) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("styleNo", c.styleNo());
        if (c.styleNm() != null) m.put("name", c.styleNm());
        m.putAll(more);
        return m;
    }

    private static Outcome outcome(String tool, List<Map<String, Object>> rows, LocalDateTime at) { return new Outcome(tool, null, Map.of(), null, null, null, at, rows, Map.of(), Map.of(), rows.size(), false); }

    /** 앞 회차에서 이미 확인을 거쳐 보인 제안과 종합. 다시 정리할 때의 근거이고, 새로 조회한 값이 아니다. 없으면 null */
    static Outcome before(JsonNode previous, LocalDateTime at) {
        List<Map<String, Object>> rows = new ArrayList<>();
        JsonNode s = previous == null ? null : previous.path("synthesis");
        if (s == null || !s.isObject()) return null;
        for (String list : List.of("findings", "actions")) for (JsonNode x : s.path(list)) rows.add(Map.of("text", x.path("text").asString("")));
        return rows.isEmpty() ? null : outcome("previous_meeting", rows, at);
    }

    static Set<String> agentsBefore(JsonNode previous) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (JsonNode f : previous.path("synthesis").path("findings")) f.path("agents").forEach(x -> out.add(x.asString("")));
        for (JsonNode x : previous.path("synthesis").path("actions")) out.add(x.path("agent").asString(""));
        return out;
    }

    /** 다음 회차의 총괄이 읽는 앞 제안. "아까 제안한 것 중에서"를 알아듣게 번호와 드는 품까지 */
    static String told(JsonNode previous) {
        JsonNode s = previous == null ? null : previous.path("synthesis");
        if (s == null || !s.isObject()) return "";
        StringBuilder b = new StringBuilder();
        for (JsonNode f : s.path("findings")) b.append("\n- 종합: ").append(f.path("text").asString(""));
        for (JsonNode x : s.path("actions")) b.append("\n- 제안 ").append(x.path("no").asInt()).append(" (").append(x.path("agent").asString("")).append(", 드는 품 ").append(effort(x.path("effort").asString(""))).append("): ").append(x.path("text").asString(""));
        return b.toString();
    }

    static String effort(String e) { return switch (e) { case "LOW" -> "적음"; case "MID" -> "보통"; case "HIGH" -> "큼"; default -> "모름"; }; }

    /** 화면과 음성이 그대로 쓰는 글. 품은 조회한 값이 아니라 어림이라고 적는다 */
    static String text(AiAnswer.Synthesis s) {
        StringBuilder b = new StringBuilder();
        s.findings().forEach(f -> b.append(f.text()).append('\n'));
        if (!s.actions().isEmpty()) {
            b.append("해 볼 일 (드는 품은 AI의 어림):\n");
            s.actions().forEach(x -> b.append(x.no()).append(". ").append(x.text()).append(" (").append(effort(x.effort())).append(")\n"));
        }
        return b.toString();
    }
}
