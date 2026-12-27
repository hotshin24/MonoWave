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
        if (a == null || lookup == null) return a;
        boolean own = own(a, said(answer));
        return a.withOrigin(new AiAnswer.Origin(lookup.name(), own ? "MODEL" : "SERVER", switch (lookup) {
            case MODEL, MODEL_AGAIN -> "AI가 도구를 골라 찾았습니다." + (lookup == Lookup.MODEL_AGAIN ? " 처음에는 부르지 않아 서버가 한 번 다시 물었습니다." : "") + (own ? "" : " 보이는 글은 서버가 조회한 값으로 썼습니다.");
            case SERVER -> "AI가 도구를 부르지 않아 서버가 대신 찾았습니다.";
            case SERVER_ONLY -> "몸 이야기가 있어 AI에 보내지 않고 서버가 상품 조건으로 찾았습니다.";
            case NONE -> own ? "자료를 찾지 않고 AI가 답했습니다." : "자료를 찾지 않았고 보이는 글은 서버가 썼습니다.";
        }));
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
