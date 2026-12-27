package com.shop.ai.run;

import com.shop.ai.engine.AiRunAllowance;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;






final class MeetingFollowUp {

    private MeetingFollowUp() {}

    /** 까닭은 둘 가운데 하나만 고르게 하고 글은 서버가 쓴다: 모델이 쓴 까닭에는 조회하지 않은 숫자가 들 수 있다 */
    enum Why {
        MISSING("첫 답에 물음에 답할 자료가 빠져 있어"), MISMATCH("첫 답들의 값이 서로 어긋나");

        final String told;

        Why(String told) { this.told = told; }
    }

    enum Result {
        DONE("다시 불러 확인했습니다."), FAILED("다시 불렀으나 답을 받지 못해, 처음 결론을 그대로 보입니다."),
        NO_BUDGET("이번 회의에 남은 사용량이 모자라 다시 부르지 못했습니다."), NO_TIME("이번 회의에 남은 시간이 모자라 다시 부르지 못했습니다."),
        NOT_AVAILABLE("볼 권한이 없거나 지금 쓸 수 없는 도우미라 다시 부르지 못했습니다.");

        final String told;

        Result(String told) { this.told = told; }
    }

    /** 총괄이 고른 것 */
    record More(String agent, Why why, String question) {}

    static final int QUESTION = 200;
    /** 더 부르는 데 드는 호출: 도우미가 자료를 읽고(1) 답하고(1), 총괄이 다시 모은다(1). 끊긴 호출을 다시 부르는 것까지 넣어 이보다 많이 부르지 않는다 */
    static final int CHILD_CALLS = 2, CALLS = CHILD_CALLS + 1;
    /** 도우미 하나가 두 번 묻는 데 잡아 두는 입력과 답. 보내는 바이트로 잡으므로 실제 토큰보다 크다 */
    static final long CHILD_INPUT = 25_000, CHILD_OUTPUT = 1_800;

    /** 켜졌을 때만 모으기의 물음에 붙인다. 지시문(resources/ai)은 그대로라 끄면 지금과 같은 글이 간다 */
    static final String ASK = "\n[더 볼 것] 답에 more도 함께 적는다. 사람의 물음에 답할 자료가 첫 답들에 빠졌으면 why를 MISSING으로, 두 도우미의 값이 같은 것을 두고 서로 어긋나면 MISMATCH로 하고, 그것을 확인할 도우미 하나를 agent에, 확인할 것을 question에 한 문장으로 적는다. "
            + "question에는 첫 답들에 나온 품번과 값을 쓰고 새 숫자를 만들지 않는다. 처리(승인, 해제, 재실행)를 맡기지 않는다. 지금 자료로 답할 수 있으면 agent와 why를 NONE으로, question을 빈 글로 둔다. findings와 actions는 more와 상관없이 지금 자료로 끝까지 적는다. 다시 부르는 것은 한 번뿐이다.";

    /** 모으기의 답 모양에 more를 더한 것 */
    static Map<String, Object> schema(Map<String, Object> order, List<String> members) {
        List<String> agents = new ArrayList<>(members);
        agents.add("NONE");
        @SuppressWarnings("unchecked") Map<String, Object> p = new LinkedHashMap<>((Map<String, Object>) order.get("properties"));
        p.put("more", Map.of("type", "object", "additionalProperties", false, "required", List.of("agent", "why", "question"), "properties",
                Map.of("agent", Map.of("type", "string", "enum", agents), "why", Map.of("type", "string", "enum", List.of("NONE", "MISSING", "MISMATCH")), "question", Map.of("type", "string"))));
        @SuppressWarnings("unchecked") List<String> required = new ArrayList<>((List<String>) order.get("required"));
        required.add("more");
        return Map.of("type", "object", "additionalProperties", false, "required", List.copyOf(required), "properties", p);
    }

    /** 더 볼 것. 없거나, 고르지 않았거나, 모양이 틀리면 null: 다시 부르지 않고 첫 결론을 쓴다 */
    static More read(String raw, List<String> members) {
        JsonNode m;
        try {
            m = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).path("more");
        } catch (JacksonException e) {
            return null;
        }
        String agent = m.path("agent").asString(""), why = m.path("why").asString(""), q = m.path("question").asString("").strip().replaceAll("\\s+", " ");
        if (!members.contains(agent) || !why.equals("MISSING") && !why.equals("MISMATCH") || q.length() < 5 || q.length() > QUESTION) return null;
        return new More(agent, Why.valueOf(why), q);
    }

    /** more를 뺀 모으기의 답. 순서를 읽는 쪽은 모르는 칸이 있으면 답 전체를 버린다 */
    static String without(String raw) {
        try {
            JsonNode a = AiRunStore.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
            if (!(a instanceof tools.jackson.databind.node.ObjectNode o) || !o.has("more")) return raw;
            o.remove("more");
            return AiRunStore.JSON.writeValueAsString(o);
        } catch (JacksonException e) {
            return raw;
        }
    }

    /**
     * 부르기 전에 셈한다. 모자라면 까닭, 부를 수 있으면 null. 셈이 맞아도 부르는 자리에서 몫을 다시 검사하므로 상한은 넘지 않는다
     * @param reportInput 다시 모으는 데 남길 입력 @param reportReply 다시 모으는 데 남길 답
     */
    static Result blocked(AiRunAllowance.Caps caps, int calls, long input, long output, long reportInput, long reportReply, long leftNanos, long totalNanos) {
        if (calls + CALLS > caps.modelCalls() || input + CHILD_INPUT + reportInput > caps.inputTokens() || output + CHILD_OUTPUT + reportReply > caps.outputTokens()) return Result.NO_BUDGET;
        return leftNanos < totalNanos / 3 ? Result.NO_TIME : null;
    }
}
