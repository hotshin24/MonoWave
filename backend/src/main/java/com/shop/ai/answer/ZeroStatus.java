package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;






public final class ZeroStatus {

    /** 도구가 안내(note)에 적는 말. 숫자를 넣지 않는다 */
    public static final String NONE = "건이 없는 것: ";
    private static final Pattern ZERO = Pattern.compile("(?<![0-9,.])0 ?건");
    /** 도구마다 센 것. "보류 주문은 0건"을 환불의 보류로 확인하지 않는다 */
    private static final Map<String, String> COUNTED = Map.of("order_status", "주문", "hold_reasons", "주문", "open_shipments", "출고", "open_refunds", "환불 요청|환불", "inquiry_status", "문의");
    /** 이보다 짧은 이름("요청", "보류", "접수")은 다른 말의 일부일 수 있어 센 것의 이름이 뒤에 와야 한다. "환불 요청은 0건"은 모든 환불을 말한다. 보류 사유("고객 요청")도 같다 */
    private static final int SHORT = 3;
    /** 바로 앞에서 다른 상태와 이어 말한 것: "배송 중과 결제 대기는 0건" */
    private static final Pattern JOINED = Pattern.compile("(?:[가-힣](?:과|와|하고|이랑|랑)|(?:^| )(?:및|또는|그리고)|[·/&+]) ?$");

    private ZeroStatus() {}

    /** 확인된 "0건"을 지운 글 */
    static String known(String s, Collection<Outcome> evidence) {
        if (!ZERO.matcher(s).find()) return s;
        List<String> some = evidence.stream().filter(Outcome::ok).flatMap(o -> o.rows().stream()).flatMap(r -> Stream.of(r.get("status"), r.get("reason"))).filter(String.class::isInstance).map(String.class::cast).distinct().toList();
        for (Outcome o : evidence) if (o.ok() && COUNTED.containsKey(o.tool())) s = known(s, o, some);
        return s;
    }

    private static String known(String s, Outcome o, List<String> some) {
        String note = Objects.toString(o.conditions().get("note"), "");
        int at = note.indexOf(NONE);
        if (at < 0) return s;
        // 다른 기간이나 다른 도구의 줄에 있는 이름은 어느 쪽의 말인지 모른다
        List<String> none = Stream.of(note.substring(at + NONE.length()).replaceAll("[.]$", "").split(", ")).filter(n -> !some.contains(n)).toList();
        if (none.isEmpty()) return s;
        // 긴 이름을 먼저 본다: "결제 완료"를 "완료"로 읽지 않는다
        String names = Stream.concat(none.stream(), some.stream()).sorted(Comparator.comparingInt(String::length).reversed()).map(Pattern::quote).collect(Collectors.joining("|"));
        Pattern listed = Pattern.compile("(?:" + names + "), ?$");   // "배송 중, 결제 대기는 0건". "결제 만료는 4건, 결제 대기는 0건"은 따로 센 말이다
        // 사이에 올 수 있는 말을 정해 둔다. "결제 대기가 아닌", "결제 대기를 뺀", "처리 중에 기한이 지난"은 다른 것의 0건이다
        Pattern said = Pattern.compile("(?<![가-힣])(" + names + ")(?:(?:으로|로) 보류(?:된|한| 중인))?(?: ?상태)?(?:인|의)? ?(" + COUNTED.get(o.tool()) + ")?(?: ?건| 것)?(?:은|는|이|가|도|:)? ?(?:지금 |현재 |모두 )?0 ?건");
        return said.matcher(s).replaceAll(m -> {
            String before = s.substring(0, m.start());
            boolean clear = none.contains(m.group(1)) && (m.group(1).length() > SHORT && !o.tool().equals("hold_reasons") || m.group(2) != null) && !JOINED.matcher(before).find() && !listed.matcher(before).find();
            return Matcher.quoteReplacement(clear ? m.group(1) + " 없음" : m.group());
        });
    }
}
