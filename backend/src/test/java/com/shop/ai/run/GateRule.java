package com.shop.ai.run;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 비용의 문(paid_gate.mjs의 personal)이 업체로 가는 글을 막는 규칙 가운데 전화번호. 문은 한 번 막으면 닫히므로 우리가 만든 글이 걸리면 모든 질문이 멈춘다 (12-27 20:11).
 * 문이 금액으로 아는 수만 뺀다. 문은 이름을 더 많이 알므로 여기서 걸린 것을 문은 지나 보낼 수도 있다.
 */
public final class GateRule {
    private static final JsonMapper JSON = JsonMapper.shared();
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?82[ .-]?)?0?1[016789][ .-]?\\d{3,4}[ .-]?\\d{4}(?!\\d)"
            + "|(?<!\\d)(?<!\\d\\.)(?:0|\\+[^\\p{L}\\p{N}\",\\n]{0,3}82[^\\p{L}\\p{N}\",\\n]{0,3}0?[^\\p{L}\\p{N}\",\\n]{0,3})1[016789](?:[^\\p{L}\\p{N}\",\\n]{0,3}\\d){7,8}(?!\\d)");
    private static final Pattern MONEY = Pattern.compile("(?:Amt|Qty|Cnt|Count|Price)$");

    private GateRule() {}

    /** @param body 업체로 간 JSON. 전화번호로 읽히는 자리와 글자, 없으면 빈 목록 */
    public static List<String> inBody(String body) { return in(JSON.readTree(body)); }

    public static List<String> in(Object sent) {
        List<String> out = new ArrayList<>();
        walk(sent instanceof JsonNode n ? n : JSON.valueToTree(sent), "", "", false, out);
        return out;
    }

    private static void walk(JsonNode n, String at, String name, boolean data, List<String> out) {
        if (n.isArray()) {
            for (JsonNode x : n) walk(x, at + "[]", name, data, out);
        } else if (n.isObject()) {
            String type = n.path("type").isString() ? n.path("type").asString() : "";
            for (var e : n.properties()) {
                String k = e.getKey(), text = e.getValue().isString() ? e.getValue().asString() : "";
                if (type.equals("tool_use") && k.equals("id") || type.equals("tool_result") && k.equals("tool_use_id")) continue;   // 업체가 만든 번호
                if (type.equals("tool_result") && k.equals("content") && text.startsWith("{")) walk(JSON.readTree(text), at + ".content", "", true, out);
                else walk(e.getValue(), at + "." + k, k, data || type.equals("tool_use") && k.equals("input"), out);
            }
        } else if (!(data && n.isNumber() && MONEY.matcher(name).find()))
            PHONE.matcher(n.isString() ? n.asString() : n.toString()).results().forEach(m -> out.add(at + "=" + m.group()));
    }
}
