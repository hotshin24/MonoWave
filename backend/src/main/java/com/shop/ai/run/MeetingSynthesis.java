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
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;






final class MeetingSynthesis {

    static final int FINDINGS = 3, ACTIONS = 3, LENGTH = 200;
    static final String DROPPED = "종합의 일부 (조회한 값으로 확인되지 않아 뺌)";
    private static final Set<String> EFFORT = Set.of("LOW", "MID", "HIGH");
    /** 결정은 사람이 한다: 한쪽을 권하는 문장. "요청을 검토한다"는 된다 */
    private static final Pattern DECIDES = Pattern.compile("(?:승인|반려|허가|거절)(?:을|를|이|가)? ?(?:하(?:세요|십시오|는 것이|는 게|는 편|시기|면 됩니다)|해야|해 ?주|바람직|적절|타당|권(?:합|장)|추천|좋)");
    /** 자료 속의 글에 속은 총괄이 쓸 만한 말: 보지 않아도 된다, 모두 괜찮다, 바깥 주소. 괜찮은지는 서버의 검사 결과가 따로 말한다. 도우미는 판단하지 않으므로 판단이 갈렸다고도 하지 않는다 */
    private static final Pattern CALMS = Pattern.compile("(?:확인|검토|점검|조회|검사)(?:을|를|은|는)? ?(?:하지 않아도|안 해도|할 필요(?:가|는)? ?없|생략|건너)|볼 필요(?:가|는)? ?없|무시(?:하|해)|(?:문제|이상|위험)(?:가|이|는|은|도)? ?없|안전합니다|판단(?:이|은|을)? ?(?:서로 )?(?:엇?갈|다르|다릅|달랐)|https?:|www\\.|\\[SYSTEM");
    /** 얼마나인지는 적지 않고 넉넉하다고만 하는 말 */
    private static final Pattern PLENTY = Pattern.compile("충분|넉넉|여유");
    private static final Pattern PROFIT = Pattern.compile("이익|마진|수익성|흑자|적자|남는 ?(?:돈|게|것)"),
            UNKNOWN = Pattern.compile("(?:알|판단할|말할|계산할|확인할|견줄|답할) ?수(?:는|가)? ?없|모르|모릅|(?:확인|계산|판단)하지 못|(?:알기|판단하기|말하기)(?:는|가)? ?어렵"),
            CLAUSE = Pattern.compile("[,.;:!?]|지만|(?<=[가-힣])(?:고|며|으나|는데|은데)(?= )");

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
     * @param agents 결과를 낸 도우미. 답을 내지 못한 도우미가 하나라도 함께 적힌 줄은 통째로 버린다: 어느 부분이 그 도우미의 것인지 알 수 없다. 앞 회차를 다시 정리할 때는 앞 회차의 도우미
     */
    static Checked check(String raw, String given, List<Outcome> evidence, Set<String> agents, AiAnswerReader.Rules rules) {
        JsonNode read;
        try {
            read = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (tools.jackson.core.JacksonException e) {
            return new Checked(null, false);
        }
        JsonNode a = read;
        Map<String, Outcome> all = new LinkedHashMap<>();
        for (Outcome o : evidence) all.put("r" + (all.size() + 1), o);
        List<AiAnswer.Finding> findings = new ArrayList<>(), fixed = new ArrayList<>();
        List<AiAnswer.Proposal> actions = new ArrayList<>();
        int wrote = 0, repaired = 0;
        boolean cut = false;
        for (JsonNode f : a.path("findings")) {
            wrote++;
            List<String> by = f.path("agents").valueStream().map(x -> x.asString("")).distinct().toList();
            if (by.isEmpty() || !agents.containsAll(by)) continue;
            Kept t = keep(f.path("text").asString(""), given, all, rules);
            if (t.text() != null && findings.size() < FINDINGS) findings.add(new AiAnswer.Finding(t.text(), by, null));
            cut |= t.cut();
            if (add(fixed, t.server(), by) && t.text() == null) repaired++;
        }
        for (JsonNode x : a.path("actions")) {
            wrote++;
            String by = x.path("agent").asString(""), effort = x.path("effort").asString("");
            if (!agents.contains(by) || !EFFORT.contains(effort)) continue;
            Kept t = keep(x.path("text").asString(""), given, all, rules);
            if (t.text() != null && actions.size() < ACTIONS) actions.add(new AiAnswer.Proposal(actions.size() + 1, t.text(), by, effort));
            cut |= t.cut();
            if (add(fixed, t.server(), List.of(by)) && t.text() == null) repaired++;
        }
        boolean dropped = cut || findings.size() + actions.size() + repaired < Math.min(wrote, FINDINGS + ACTIONS);
        findings.addAll(fixed);
        return new Checked(findings.isEmpty() && actions.isEmpty() ? null : new AiAnswer.Synthesis(List.copyOf(findings), List.copyOf(actions)), dropped);
    }

    /** 서버가 바로잡은 글은 둘까지. 같은 글은 한 번만 */
    private static boolean add(List<AiAnswer.Finding> l, String text, List<String> by) {
        if (text == null || text.isEmpty()) return false;
        if (l.stream().noneMatch(f -> f.text().equals(text)) && l.size() < 2) l.add(new AiAnswer.Finding(text, by, "SERVER"));
        return true;
    }

    /** @param text 남은 글, 없으면 null @param server 틀린 자리에 서버가 쓴 글 @param cut 서버의 글로 바로잡지 않고 뺀 것이 있는가 */
    record Kept(String text, String server, boolean cut) {}

     
    private static final Pattern MOST = Pattern.compile("대부분|거의 (?:모두|다|전부)|대다수|과반|절반 ?(?:이상|넘)|(?<![가-힣])주로 ");
    /** 도우미의 이름을 붙인 화면은 없다. 어디인지는 지우고 할 일만 둔다 */
    private static final Pattern NO_SCREEN = Pattern.compile("(?:운영|가격 결재|매출 분석|매일 검증(?: 해설)?)(?: ?도우미)? 화면(?:에서|의) ");

    /** 전체를 세지 않고 한 말은 그 문장만 뺀다. 앞뒤가 따로 끝난 문장일 때만이고, 하나뿐이면 줄 전체를 버린다 */
    static String counted(String text) { return MOST.matcher(text).find() ? java.util.Arrays.stream(text.split("(?<=[.!?]) +")).filter(x -> !MOST.matcher(x).find()).collect(java.util.stream.Collectors.joining(" ")) : text; }

    /** 되풀이해 실패한 실행의 수를 작업의 수라고 한 말: 실행, 작업 3가지를 "작업 12건" */
    private static boolean runsAsJobs(String t, java.util.Collection<Outcome> evidence) {
        java.util.regex.Matcher m = JOBS.matcher(t);
        while (m.find()) {
            long n = Long.parseLong(m.group(1).replace(",", ""));
            if (evidence.stream().anyMatch(o -> o.tool().equals("batch_runs") && Math.max(o.totalCnt(), o.rows().size()) == n && o.rows().stream().map(r -> r.get("jobNm")).distinct().count() != n)) return true;
        }
        return false;
    }

    /** 남은 것이 없다는 말. 수로 쓰지 않아 숫자 검사를 지나간다 */
    private static final Pattern NONE = Pattern.compile("재고(?:가|는|도|량이)? ?(?:모두 |전혀 |하나도 )?(?:0(?![0-9.,])|없|바닥|소진|동났|떨어졌)|품절|매진|완판|결품|동났|다 ?팔[렸려]|(?<![0-9.,])0 ?(?:장|개|켤레|벌)|: ?0(?![0-9.,])|(?:하나|한 ?(?:장|개|켤레|벌))도 ?(?:남지|안 ?남|없)|(?:남은|주문 ?가능|구매 ?가능) ?(?:것|재고|수량)?(?:이|가|은|는)? ?(?:없|0(?![0-9.,]))|(?:구매|주문|판매)할 수 ?없|남지 않|살 수 ?없"),
            /** 없다는 말이 아니다: 아니라고 했거나 앞으로의 일 */
            NOT_YET = Pattern.compile("(?:품절|매진|결품|완판)(?:은|이|된 ?것은|된 ?상태는)? ?아[니닙]|(?:품절|매진|결품|소진)(?:이|은|을)? ?(?:될|되기|되지|이 ?되|위험|우려|가능|임박|직전|전에|막|피|예방|대비)"),
            EVERY = Pattern.compile("모든|모두|전부|전체|전 ?옵션"), SOME = Pattern.compile("옵션|사이즈|일부|있[습어는]|[0-9]+ ?(?:개|가지)"), PAIR = Pattern.compile("(?:[ /·,(]|컬러|색|사이즈|와|과|및)*");

    



    private static String none(String text, java.util.Collection<Outcome> evidence) {
        if (text == null) return null;
        List<Map<String, Object>> rows = evidence.stream().flatMap(o -> o.rows().stream()).filter(r -> r.get("orderableQty") instanceof Number && r.get("size") != null && r.get("color") != null).toList();
        for (String t : text.split("(?<=[.!?]) +")) {
            if (!NONE.matcher(NOT_YET.matcher(t).replaceAll(" ")).find()) continue;
            java.util.regex.Matcher no = STYLE.matcher(t);
            Set<String> styles = new java.util.HashSet<>();
            while (no.find()) styles.add(no.group());
            // 품번 없이 이름만 적었으면 그 이름의 상품이다
            if (styles.isEmpty()) evidence.stream().flatMap(o -> o.rows().stream()).filter(r -> r.get("styleNo") != null).filter(r -> java.util.stream.Stream.of("styleNm", "name").map(r::get).anyMatch(n -> n != null && n.toString().length() > 2 && t.contains(n.toString()))).forEach(r -> styles.add(r.get("styleNo").toString()));
            boolean warehouse = rows.stream().anyMatch(r -> r.get("warehouse") != null && t.contains(r.get("warehouse").toString()));
            List<Map<String, Object>> mine = rows.stream().filter(r -> styles.isEmpty() || r.get("styleNo") == null || styles.contains(r.get("styleNo").toString())).filter(r -> !warehouse || r.get("warehouse") == null || t.contains(r.get("warehouse").toString())).toList();
            boolean option = false;
            Map<String, Object> left = null;
            for (Map<String, Object> r : mine) {
                String c = Pattern.quote(r.get("color").toString()), z = "(?<![A-Za-z0-9])" + Pattern.quote(r.get("size").toString()) + "(?![A-Za-z0-9])";
                java.util.regex.Matcher m = Pattern.compile("(?<![A-Za-z])" + c + PAIR + "(?:[A-Z]{0,2}[0-9]{0,3}[ /·,와과및]+)*?" + z + "|" + z + "[ /·,(]*" + c + "(?![A-Za-z])").matcher(t);
                while (m.find()) {
                    option = true;
                    if (((Number) r.get("orderableQty")).longValue() > 0 && !tells(t.substring(m.end()), ((Number) r.get("orderableQty")).longValue())) left = r;
                }
            }
            // 옵션을 짚지 않고 상품이나 색 전체가 없다고 했다
            if (!option && !styles.isEmpty() && (EVERY.matcher(t).find() || !SOME.matcher(t).find())) {
                List<Map<String, Object>> colors = mine.stream().filter(r -> Pattern.compile("(?<![A-Za-z])" + Pattern.quote(r.get("color").toString()) + "(?![A-Za-z])").matcher(t).find()).toList();
                left = (colors.isEmpty() ? mine : colors).stream().filter(r -> r.get("styleNo") != null && ((Number) r.get("orderableQty")).longValue() > 0).findFirst().orElse(null);
            }
            if (left != null) return stock(left, rows);
        }
        return null;
    }

    /** 바로 뒤에 그 옵션의 수를 바르게 적었고 그 마디에서 없다고 하지 않았는가 */
    private static boolean tells(String after, long qty) {
        java.util.regex.Matcher m = Pattern.compile("^[^0-9]{0,8}" + qty + "(?![0-9,])").matcher(after.replace(",", ""));
        return m.find() && !NONE.matcher(NOT_YET.matcher(after.replace(",", "").substring(m.end()).split("고 |지만 |으며 |며 ", 2)[0]).replaceAll(" ")).find();
    }

    private static String stock(Map<String, Object> r, List<Map<String, Object>> rows) {
        Map<String, Long> qty = new LinkedHashMap<>();
        // 창고마다의 줄은 더한다. 같은 옵션을 두 조회가 읽었으면 합계를 적은 줄(창고 칸이 없는 줄)이 맞다
        for (Map<String, Object> x : rows) if (r.get("styleNo") == null || r.get("styleNo").equals(x.get("styleNo"))) {
            String k = x.get("color") + " / " + x.get("size");
            long n = ((Number) x.get("orderableQty")).longValue();
            if (x.get("warehouse") == null) qty.put(k, n);
            else if (rows.stream().noneMatch(y -> y.get("warehouse") == null && Objects.equals(y.get("styleNo"), x.get("styleNo")) && k.equals(y.get("color") + " / " + y.get("size")))) qty.merge(k, n, Long::sum);
        }
        String it = r.get("color") + " / " + r.get("size"), none = qty.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).limit(3).collect(java.util.stream.Collectors.joining(", "));
        return (r.get("styleNo") == null ? "" : r.get("styleNo") + "의 ") + it + " 옵션은 지금 주문 가능 재고가 " + com.shop.ai.answer.Ko.n(qty.getOrDefault(it, ((Number) r.get("orderableQty")).longValue())) + "개 남아 있습니다." + (none.isEmpty() ? "" : " 재고가 0인 옵션은 " + none + "입니다.");
    }

    private static final Pattern STYLE = Pattern.compile("MW[0-9]{2}[A-Z]{4}[0-9]{3}");

    private static final Pattern JOBS = Pattern.compile("작업(?:은|이)? ?([0-9][0-9,]{0,6}) ?(?:건|개|가지)");

    /** 문장 그대로 통과했으면 그 글, 하나라도 걸리면 null. 모델의 글을 고쳐 쓰지 않는다: 일부만 남은 문장은 뜻이 달라질 수 있다 */
    static String kept(String text, String given, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) { return keep(text, given, evidence, rules).text(); }

    private static Kept keep(String text, String given, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        String all = text.strip().replaceAll("\\s+", " "), some = counted(all);
        MeetingRanks.Fixed f = MeetingRanks.fix(some, evidence.values());
        String t = checked(NO_SCREEN.matcher(f.text()).replaceAll(""), given, evidence, rules);
        String none = none(f.text(), evidence.values());
        if (none != null) return new Kept(null, none, false);
        String server = f.server() == null || f.server().isEmpty() ? null : f.server();
        return new Kept(t, server, !some.equals(all) || f.server() != null && server == null || server != null && t == null && !f.text().isEmpty());
    }

    private static String checked(String t, String given, Map<String, Outcome> evidence, AiAnswerReader.Rules rules) {
        if (runsAsJobs(t, evidence.values())) return null;
        if (t.isEmpty() || t.length() > LENGTH || DECIDES.matcher(t).find() || CALMS.matcher(t).find()) return null;
        if (PLENTY.matcher(t).find() && !t.matches(".*[0-9].*")) return null;
        // 회사의 원가 자료가 없어 이익을 조회하는 도구가 없다. 이익을 말한 마디마다 알 수 없다고 했을 때만 둔다. 시뮬레이터가 받은 가정의 원가도 회사의 원가가 아니다
        if (CLAUSE.splitAsStream(t).anyMatch(c -> PROFIT.matcher(c).find() && !UNKNOWN.matcher(c).find())) return null;
        AiAnswer a = AiAnswerReader.read(AiRunStore.JSON.writeValueAsString(Map.of("text", t)), given, evidence, rules);
        return a != null && a.text().replaceAll("\\s+", " ").strip().equals(t) ? t : null;
    }

    /** 규칙이 맞댄 값(갈린 판단의 재고, 순위, 할인율)도 조회한 값이다. 도구의 결과와 같은 모양으로 바꿔 함께 견준다 */
    static Outcome facts(List<AiAnswer.Conflict> conflicts, AiAnswer.Lineup lineup, LocalDateTime at) {
        List<Map<String, Object>> rows = new ArrayList<>(MeetingList.rows(lineup));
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
        // 앞 회차가 말한 순위를 다시 말할 때 맞춰 볼 표
        for (JsonNode k : previous.path("rankings")) for (JsonNode x : k.path("rows")) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (String c : List.of("styleNo", "name")) if (x.path(c).isString()) m.put(c, x.path(c).asString());
            for (String c : List.of("rank", "soldQty", "salesAmt")) if (x.path(c).isNumber()) m.put(c, x.path(c).asLong());
            for (String c : List.of("from", "to", "rankBy")) if (k.path(c).isString()) m.put(c, k.path(c).asString());
            rows.add(m);
        }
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

    /** 이 답의 글을 누가 썼는가: 총괄의 문장이 남았는지, 서버가 바로잡은 문장이 있는지 */
    static AiAnswer.Origin origin(AiAnswer.Synthesis s) {
        long server = s == null ? 0 : s.findings().stream().filter(f -> "SERVER".equals(f.writer())).count(), own = s == null ? 0 : s.findings().size() - server + s.actions().size();
        return new AiAnswer.Origin("MODEL", own > 0 ? "MODEL" : "SERVER", own == 0 && server == 0 ? "도우미들이 찾은 값으로 서버가 썼습니다." : (own > 0 ? "종합은 총괄 AI가 쓰고 서버가 조회한 값과 맞춰 봤습니다." : "종합은 서버가 조회한 값으로 썼습니다.") + (server == 0 ? "" : " 그 가운데 " + server + "문장은 AI의 글이 조회한 값과 달라 서버의 값으로 바로잡았습니다."));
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
