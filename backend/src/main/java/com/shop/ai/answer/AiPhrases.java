package com.shop.ai.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.List;
import java.util.Map;

/**
 * 모델이 글을 쓰지 않는 도우미의 문장표. 모델은 정해 둔 항목과 근거 자료의 번호만 고르고, 문장은 여기서 그 자료의 값으로 쓴다.
 * 항목에 승인·반려의 권유와 법 위반의 판정을 두지 않으므로, 모델이 무엇을 돌려줘도 그런 문장은 나올 수 없다.
 * 사람이 적은 글(요청 제목, 사유 설명)을 문장에 옮기지 않는다: 그 안의 지시문이 서버의 말처럼 보이게 된다.
 */
public interface AiPhrases {

    /** 모든 답의 끝에 늘 있는 문장 (AI-표지 B) */
    String HUMAN = "최종 판단과 승인은 사람이 합니다.";
    /** 고른 것이 하나도 남지 않았을 때 */
    String CANNOT = "이 자료로는 답할 수 없습니다.";
    int MAX = 8;

    /**
     * @param name 답하지 못했을 때 화면에 보일 이름
     * @param when 모델에게 알려 줄, 이 항목을 고르는 때
     * @param needsData 근거 자료가 있어야 고를 수 있는지. 아니면 자료 없이 고를 수 있다
     */
    record Item(String code, String name, String when, boolean needsData) {}

    /** 모델이 고른 것 하나. ref는 이번 실행의 도구 결과 번호이고, styleNo는 그 자료에 있는 품번이다. row는 그 자료의 줄 번호(0부터)로, 어느 요청이나 문장을 말하는지 가리킨다. 가리키지 않으면 null */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Pick(String item, String styleNo, String ref, Integer row) {
        public Pick(String item, String styleNo, String ref) { this(item, styleNo, ref, null); }
    }

    /** 고를 수 있는 항목 전부. 문장은 이 차례로 나온다 */
    List<Item> items();

    /** @param data 근거 자료. 자료가 필요 없는 항목이면 null. 돌려주는 값이 null이면 이 자료로는 그 항목을 쓸 수 없고, ""이면 {@link #together}가 대신 말한다 */
    String write(Pick pick, Outcome data);

    



    default List<Pick> along(List<Pick> picks, Map<String, Outcome> evidence) { return List.of(); }

    /** 질문의 글만 보고 서버가 늘 먼저 말할 것. 모델이 도구를 부르지 않거나 아무것도 고르지 않아도 나온다 */
    default List<String> onQuestion(String question) { return List.of(); }

    /** 고른 줄이나 읽은 자료 둘 이상을 견준 말. 문장 하나는 자료 하나만 보므로 둘을 늘어놓기만 하고 견주지 않은 일이 있었다 (실제 답). 모델이 견주는 항목을 골랐으면 앞에, 고르지 않았으면 고른 것의 문장 뒤에 나온다 */
    default Both together(List<Pick> picks, Map<String, Outcome> evidence) { return Both.NONE; }

    record Both(List<String> first, List<String> last) { public static final Both NONE = new Both(List.of(), List.of()); }

    /**
     * 쓸 문장이 하나도 없을 때의 말. 무엇을 묻는지 몰라 찾지 않은 것과 자료에 없는 것을 나눈다
     * @param looked 도구를 부르기는 했는지. 거절되거나 실패한 조회도 부른 것이다
     */
    default String nothing(boolean looked) { return CANNOT; }

    /** 고른 것과 상관없이 늘 보이는 확인할 점. 서버의 규칙이 정한 것이다 */
    List<String> checkPoints(Map<String, Outcome> evidence);
}
