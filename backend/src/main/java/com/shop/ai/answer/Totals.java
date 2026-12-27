package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 한 종류의 건수를 전체처럼 말한 문장을 찾는다. 첫 실제 답이 취소 확인 지연 1건을 "출고가 멈춘 건은 1건"이라고 했다.
 * 표에 있는 수라서 "자료에 없는 수" 검사는 지나간다. 종류의 이름 없이 멈춘 출고의 건수를 말하면 서버가 센 전체와 같아야 한다.
 * 종류끼리 더한 수도 막는다: 같은 출고가 두 종류에 함께 들 수 있어 더한 값은 전체가 아니다.
 */
final class Totals {

    private static final Pattern STALLED = Pattern.compile("출고(?:가|는|이)? ?(?:멈|정체|지연)|(?:멈춘|멈춰 ?있는|정체된|지연된) ?출고"), KIND = Pattern.compile("취소|출발|마감|지시|공급|기한|보류");
    private static final Pattern COUNT = Pattern.compile("([0-9][0-9,]*) ?(?:건|개|곳)");
    /** "멈춘 출고는 2건이고 취소…"는 나누고 "출고 정체"는 나누지 않는다 */
    private static final Pattern CLAUSE = Pattern.compile("(?<=[.!?。])\\s+|\\n|, |(?<=고)(?<!출고|재고|창고|입고|광고) |(?<=며) |(?<=지만) ");

    private Totals() {}

    static boolean partAsWhole(String text, Collection<Outcome> evidence) {
        Outcome o = evidence.stream().filter(e -> e.ok() && e.tool().equals("shipment_stalls") && !e.rows().isEmpty() && e.rows().getFirst().get("stalledCnt") instanceof Number).reduce((a, b) -> b).orElse(null);
        if (o == null) return false;
        BigDecimal all = new BigDecimal(o.rows().getFirst().get("stalledCnt").toString());
        for (String s : CLAUSE.split(NumberWords.digits(text))) {
            if (!STALLED.matcher(s).find() || KIND.matcher(s).find()) continue;
            Matcher m = COUNT.matcher(s);
            while (m.find()) if (new BigDecimal(m.group(1).replace(",", "")).compareTo(all) != 0) return true;
        }
        return false;
    }
}
