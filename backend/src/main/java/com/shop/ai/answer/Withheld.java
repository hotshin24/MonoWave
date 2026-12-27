package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;

 
public final class Withheld {

    /** 도구가 조건에 싣는 칸: 이 조회에서 뺀 주문의 수 */
    public static final String KEY = "withheldOrderCnt";

    private Withheld() {}

    /** 뺀 것이 없으면 null. 조회가 여럿이면 겹치는 주문일 수 있어 더하지 않고 가장 큰 수를 적는다 */
    public static String line(Collection<Outcome> evidence) {
        long[] n = evidence.stream().filter(Outcome::ok).map(o -> o.conditions().get(KEY)).filter(Number.class::isInstance).mapToLong(v -> ((Number) v).longValue()).filter(v -> v > 0).sorted().toArray();
        if (n.length == 0) return null;
        return n.length == 1 ? "개인정보 보호를 위해 가입 회원과 비회원의 주문 " + Ko.n(n[0]) + "건은 AI 분석에서 뺐습니다. 화면의 건수와 다를 수 있습니다."
                : "개인정보 보호를 위해 가입 회원과 비회원의 일부 주문은 AI 분석에서 뺐습니다(한 조회에서 많게는 " + Ko.n(n[n.length - 1]) + "건). 화면의 건수와 다를 수 있습니다.";
    }

    public static AiAnswer tell(AiAnswer a, Collection<Outcome> evidence) {
        String said = a == null ? null : line(evidence);
        if (said == null) return a;
        return new AiAnswer(a.text() == null || a.text().isBlank() ? said : a.text() + "\n" + said, a.tables(), a.links(), a.checkPoints(), a.drafts(), a.products(), a.sources(), a.missingParts(), a.search(), a.choices(),
                a.actions(), a.pending(), a.imageFeatures(), a.outfit(), a.meeting(), a.picks(), a.execution(), a.note());
    }
}
