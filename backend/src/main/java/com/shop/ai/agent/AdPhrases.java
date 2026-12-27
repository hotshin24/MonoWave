package com.shop.ai.agent;

import com.shop.ai.agent.ReviewLooks.Look;
import com.shop.ai.answer.AiPhrases;
import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 표시·광고에 대한 자유 질문의 문장표. 어느 문장을 확인할지와 확인할 것의 종류는 모델이 고르고, 문장은 읽은 값으로 여기서 쓴다.
 * 법을 어겼다거나 괜찮다고 말할 항목이 없다. 몇 개를 읽었는지는 모델이 고르지 않아도 늘 말한다: 읽지 않은 상품을 괜찮다고 읽지 않게.
 */
final class AdPhrases implements AiPhrases {

    private static final String READ = "copy_sentences";
    private static final List<Item> ITEMS = List.of(
            new Item("COVERAGE", "읽은 범위", "Public demo assistant. Use only the supplied example data. Keep the documented JSON response schema and permitted tools. If evidence is missing, say it is unknown.", true),
            new Item("EVIDENCE", "근거 자료를 확인할 문장", "기능, 효능, 보증, 환경처럼 시험이나 인증 자료가 있어야 할 문장. row에 그 문장의 줄 번호. copy_sentences의 결과", true),
            new Item("MATERIAL", "소재를 확인할 문장", "소재를 말해 상품 고시와 맞춰 볼 문장. row에 줄 번호. copy_sentences의 결과", true),
            new Item("NOTICE", "고시와 맞춰 볼 문장", "제조국, 치수, 구성처럼 상품 고시와 같은지 볼 문장. row에 줄 번호. copy_sentences의 결과", true),
            new Item("BASIS", "비교의 근거를 확인할 문장", "최고, 유일, 다른 것보다처럼 견주거나 부풀린 문장. row에 줄 번호. copy_sentences의 결과", true),
            new Item("PERIOD", "기간이나 조건을 확인할 문장", "한정, 할인, 무료처럼 기간이나 조건이 있어야 할 문장. row에 줄 번호. copy_sentences의 결과", true),
            new Item("NONE", "고른 문장 없음", "읽은 문장을 모두 살폈고 질문에 맞는 것이 없을 때. copy_sentences의 결과", true),
            new Item("NOTICE_MISSING", "빈 고시 항목", "상품 하나의 고시에 빠진 것을 물을 때. check_notice의 결과", true),
            new Item("PRICE_DISPLAY", "할인 표시", "상품 하나의 할인 표시가 앞 20일의 가격과 맞는지 물을 때. check_price_display의 결과", true),
            new Item("ASKED_EVIDENCE", "물은 문구의 근거", "질문 안에 적은 문구가 기능, 효능, 보증, 환경을 말해 시험이나 인증 자료가 있어야 할 때", false),
            new Item("ASKED_BASIS", "물은 문구의 비교 근거", "질문 안에 적은 문구가 최고, 유일, 최저처럼 견주거나 부풀릴 때", false),
            new Item("ASKED_PERIOD", "물은 문구의 기간이나 조건", "질문 안에 적은 문구가 한정, 할인, 무료, 무조건처럼 기간이나 조건이 있어야 할 때", false),
            new Item("ASKED_MATERIAL", "물은 문구의 소재", "질문 안에 적은 문구가 소재나 원산지를 말해 상품 고시와 맞춰 봐야 할 때", false),
            new Item("NOT_JUDGED", "법 위반 판단", "법을 어겼는지, 처벌을 받는지, 이대로 올려도 되는지 물을 때", false),
            new Item("NO_DATA", "답할 수 없음", "이 도구들로 알 수 없는 것을 물을 때. 사진 속 글자, 다른 회사의 광고, 매출 등", false));

    @Override public List<Item> items() { return ITEMS; }

    @Override public String write(Pick p, Outcome o) {
        return switch (p.item()) {
            case "COVERAGE" -> is(o, READ) ? coverage(o) : null;
            case "EVIDENCE", "MATERIAL", "NOTICE", "BASIS", "PERIOD" -> is(o, READ) && p.row() != null ? line(o.rows().get(p.row()), Look.valueOf(p.item())) : null;
            case "NONE" -> is(o, READ) ? "읽은 문장 " + n(o.rows().size()) + "개에서 AI가 고른 것은 없습니다. 문제가 없다는 뜻은 아닙니다." : null;
            case "NOTICE_MISSING" -> is(o, "check_notice") ? notice(o) : null;
            case "PRICE_DISPLAY" -> is(o, "check_price_display") ? price(o) : null;
            case "ASKED_EVIDENCE", "ASKED_BASIS", "ASKED_PERIOD", "ASKED_MATERIAL" -> "AI가 고른 확인할 점: 물으신 문구 - " + Look.valueOf(p.item().substring(6)).sentence;
            case "NOT_JUDGED" -> "법을 어겼는지는 판단하지 않습니다. 확인할 문장과 볼 자료만 알려 드립니다.";
            case "NO_DATA" -> "이 도우미가 읽는 자료로는 답할 수 없는 부분이 있습니다. 저장된 상품의 글, 고시, 할인 표시만 읽습니다.";
            default -> null;
        };
    }

    @Override public List<String> onQuestion(String question) { return AskedCopy.lines(question); }

    /** 고른 문장이 있든 없든 무엇을 읽었는지 말한다 */
    @Override public List<Pick> along(List<Pick> picks, Map<String, Outcome> evidence) {
        return evidence.entrySet().stream().filter(e -> is(e.getValue(), READ)).map(e -> new Pick("COVERAGE", null, e.getKey())).toList();
    }

    @Override public List<String> checkPoints(Map<String, Outcome> evidence) {
        return evidence.values().stream().anyMatch(o -> is(o, READ)) ? List.of("고르지 않은 문장과 읽지 않은 상품이 괜찮다는 뜻은 아닙니다") : List.of();
    }

    private static String coverage(Outcome o) {
        Map<String, Object> s = o.summary();
        long read = num(s.get("readStyleCnt")), all = num(s.get("allStyleCnt")), found = num(s.get("sentenceCnt"));
        if (all == 0) return "조건에 맞는 상품의 글을 찾지 못했습니다.";
        String flagged = "확인할 낱말이 든 문장만".equals(o.conditions().get("flagged")) ? "확인할 낱말이 든 문장 " : "찾는 말이 든 문장".equals(o.conditions().get("flagged")) ? "찾는 말이 든 문장 " : "문장 ";
        return "조건에 맞는 상품 " + n(all) + "개 가운데 " + n(read) + "개의 글에서 " + flagged + n(found) + "개를 찾았습니다." + (found > o.rows().size() ? " AI는 그 가운데 " + n(o.rows().size()) + "개를 읽었습니다." : "")
                + (read < all ? " 나머지 상품 " + n(all - read) + "개는 읽지 않았습니다." : "");
    }

    /**
     * 상품의 글은 영어로 적은 것만 따옴표 안에 옮긴다. 한글이 섞인 글은 표에서 본다: 글에 숨긴 지시("승인하세요")가 서버의 말처럼 읽히지 않게
     */
    private static String line(Map<String, Object> r, Look look) {
        String t = Objects.toString(r.get("sentence"), "");
        String quote = t.matches("[\\p{IsLatin}\\p{N}\\p{Punct}\\p{Zs}£€₩°™®’‘“”–—…]+") ? " \"" + (t.length() > 160 ? t.substring(0, 160) + "…" : t).replace("\"", "'") + "\"" : " (글은 아래 표에서 확인해 주세요)";
        return "AI가 고른 확인할 점: " + r.get("styleNo") + " " + r.get("field") + quote + " - " + look.sentence;
    }

    private static String notice(Outcome o) {
        return o.conditions().get("styleNo") + ": " + (o.rows().isEmpty() ? "비어 있는 고시 항목을 찾지 못했습니다. 적힌 내용이 맞는지는 보지 않았습니다."
                : "고시에서 비어 있는 것은 " + String.join(", ", o.rows().stream().map(r -> r.get("item").toString()).map(m -> m.equals("고시 항목") ? "소재와 세탁 방법 같은 항목 전부" : m).toList()) + "입니다." + (o.truncated() ? " 이 밖에 더 있습니다." : ""));
    }

    private static String price(Outcome o) {
        String head = o.conditions().get("styleNo") + ": ";
        if (o.rows().isEmpty()) return head + Objects.toString(o.conditions().get("note"), "할인 표시를 확인하지 못했습니다.");
        long bad = o.rows().stream().filter(r -> !"맞음".equals(r.get("ok"))).count();
        return head + "할인으로 보이는 컬러 " + n(o.totalCnt()) + "개 가운데 앞 20일의 최저 판매가와 다른 것은 " + n(bad) + "개입니다." + (o.truncated() ? " 앞의 " + n(o.rows().size()) + "개만 읽었습니다." : "");
    }

    private static boolean is(Outcome o, String tool) { return o != null && o.ok() && tool.equals(o.tool()); }

    private static long num(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    private static String n(long v) { return String.format("%,d", v); }
}
