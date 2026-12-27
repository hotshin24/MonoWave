package com.shop.ai.tool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;






@Component
public class PrivateMembers {

    private static final Logger log = LoggerFactory.getLogger(PrivateMembers.class);

    private record Span(long from, long to) {}

    private final List<Span> spans = new ArrayList<>();
    private final boolean guest;

    @Autowired
    public PrivateMembers(@Value("${shop.ai.private-members:}") String value, @Value("${shop.ai.model.mode:OFF}") String mode) {
        this(value);
        boolean outside = !mode.equalsIgnoreCase("OFF") && !mode.equalsIgnoreCase("FAKE");
        if (outside && spans.isEmpty()) log.error("!!!! 개인정보 주의: 실제 AI({})가 켜졌는데 밖으로 보내지 않을 회원(SHOP_AI_PRIVATE_MEMBERS)이 비어 있습니다. 가입 회원의 주문도 AI의 조회에 들어갑니다 !!!!", mode);
        else if (outside) log.info("밖의 AI로 보내지 않을 회원의 범위 {}개, 비회원 주문 {}", spans.size(), guest ? "뺌" : "빼지 않음");
    }

    public PrivateMembers(String value) {
        boolean g = false;
        if (value != null && !value.isBlank()) for (String part : value.split(",", -1)) {
            String s = part.strip();
            if (s.equals("GUEST")) g = true;
            else spans.add(span(s));
        }
        guest = g;
    }

    /** 아무도 빼지 않는 것 */
    public static PrivateMembers none() { return new PrivateMembers(""); }

    /** @param memberId 주문의 회원. 비회원 주문이면 null */
    public boolean has(Long memberId) { return memberId == null ? guest : spans.stream().anyMatch(s -> memberId >= s.from && memberId <= s.to); }

    private static Span span(String s) {
        if (!s.matches("[1-9][0-9]{0,17}(?:-(?:[1-9][0-9]{0,17})?)?")) throw wrong(s);
        int dash = s.indexOf('-');
        long from = Long.parseLong(dash < 0 ? s : s.substring(0, dash)), to = dash < 0 ? from : dash == s.length() - 1 ? Long.MAX_VALUE : Long.parseLong(s.substring(dash + 1));
        if (to < from) throw wrong(s);
        return new Span(from, to);
    }

    private static IllegalStateException wrong(String s) { return new IllegalStateException("shop.ai.private-members가 틀립니다: \"" + s + "\". 예: 500014-,123,200-210,GUEST"); }
}
