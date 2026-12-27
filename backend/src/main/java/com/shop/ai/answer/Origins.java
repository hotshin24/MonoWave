package com.shop.ai.answer;

import com.shop.ai.engine.AiRunLoop.Lookup;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;

/**
 * 답이 나온 길을 적는다: 모델이 도구를 골라 답했는지, 서버의 대비가 찾았는지, 서버의 사실만 남았는지. 답의 내용은 바꾸지 않는다.
 * 모델의 글이 거름에서 모두 빠지고 서버의 글만 남은 것도 여기서 드러난다
 */
public final class Origins {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Origins() {}

    /** @param answer 거르기 전의 모델 답 @param lookup 자료를 찾은 길. 모르면 null이고 아무것도 적지 않는다 */
    public static AiAnswer add(AiAnswer a, String answer, Lookup lookup) {
        if (a == null || lookup == null || a.origin() != null) return a;   // 답을 만들 때 이미 적었으면(서버가 대신 골랐다) 그대로 둔다
        boolean own = own(a, said(answer));
        return a.withOrigin(new AiAnswer.Origin(lookup.name(), own ? "MODEL" : "SERVER", switch (lookup) {
            case MODEL, MODEL_AGAIN, MODEL_PICKED_AGAIN -> "AI가 도구를 골라 찾았습니다." + (lookup == Lookup.MODEL_AGAIN ? " 처음에는 부르지 않아 서버가 한 번 다시 물었습니다." : lookup == Lookup.MODEL_PICKED_AGAIN ? " 처음에는 하나를 고르지 않아 서버가 한 번 다시 물었습니다." : "") + (own ? "" : " 보이는 글은 서버가 조회한 값으로 썼습니다.");
            case SERVER -> "AI가 도구를 부르지 않아 서버가 대신 찾았습니다.";
            case SERVER_ONLY -> "몸 이야기가 있어 AI에 보내지 않고 서버가 상품 조건으로 찾았습니다.";
            case NONE -> own ? "자료를 찾지 않고 AI가 답했습니다." : "자료를 찾지 않았고 보이는 글은 서버가 썼습니다.";
        }));
    }

    /** 모델이 찾았지만 끝내 고르지 않아 서버가 첫 번째를 골랐다. 이름이 MODEL로 시작하지 않아 AI의 성공으로 세지 않는다 */
    static AiAnswer serverPicked(AiAnswer a) { return a.withOrigin(new AiAnswer.Origin("SERVER_PICKED", "SERVER", "AI가 도구로 찾았지만 하나를 고르지 않아 서버가 조건에 맞는 첫 번째를 골랐습니다. 보이는 글은 서버가 조회한 값으로 썼습니다.")); }

    /** 회의 전체: 도우미들이 스스로 찾았는가와, 결론에 총괄(AI)이 쓴 종합이 남았는가 */
    public static AiAnswer.Origin meeting(java.util.List<AiAnswer.Origin> parts, boolean synthesis) {
        java.util.List<AiAnswer.Origin> known = parts.stream().filter(java.util.Objects::nonNull).toList();
        long model = known.stream().filter(o -> o.lookup().startsWith("MODEL")).count(), server = known.stream().filter(o -> o.lookup().equals("SERVER")).count();
        return new AiAnswer.Origin(model > 0 ? "MODEL" : server > 0 ? "SERVER" : "NONE", synthesis ? "MODEL" : "SERVER",
                "도우미의 답 " + parts.size() + "개 가운데 " + model + "개는 AI가 도구를 골라 찾았고 " + server + "개는 서버가 대신 찾았습니다. " + (synthesis ? "종합은 AI가 쓰고 서버가 자료와 맞대어 걸렀습니다." : "보이는 글은 모두 서버가 썼습니다."));
    }

    private static String said(String answer) {
        if (answer == null) return "";
        try {
            JsonNode n = JSON.readTree(answer);
            StringBuilder s = new StringBuilder();
            for (String k : new String[]{"text", "note", "say"}) if (n.path(k).isString()) s.append(n.path(k).asString()).append('\n');
            return s.toString();
        } catch (JacksonException e) {
            return "";
        }
    }

    /** 화면의 글이나 의견에 모델이 쓴 문장이 하나라도 그대로 남았는가 */
    private static boolean own(AiAnswer a, String said) {
        if (said.isBlank()) return false;
        String all = (a.text() == null ? "" : a.text()) + "\n" + (a.note() == null ? "" : a.note());
        return Arrays.stream(all.split("(?<=[.!?])\\s+|\\n")).map(String::strip).anyMatch(x -> x.length() >= 6 && said.contains(x));
    }
}
