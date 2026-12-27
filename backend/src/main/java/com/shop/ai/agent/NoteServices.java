package com.shop.ai.agent;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

/**
 * AI 의견 칸(shop.ai.model-note)을 켤 서비스의 목록. 비면 모두 끔이다. 하나를 켜려다 고객 서비스까지 함께 켜지지 않게 이름을 하나씩 적게 한다.
 * true처럼 "모두"를 뜻하는 값과 모르는 이름은 서버를 켜지 않고 거절한다
 */
public final class NoteServices {

    /** 의견 칸이 있는 도우미. 표시·광고 질문은 AD_LABEL_REVIEW에 든다 */
    public static final Set<String> KNOWN = Set.of("PRICE_REVIEW", "AD_LABEL_REVIEW", "STYLIST", "PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER", "VOICE_SHOPPING");

    private NoteServices() {}

    public static Set<String> of(String value) {
        if (value == null || value.isBlank() || value.strip().equalsIgnoreCase("false")) return Set.of();
        Set<String> out = new TreeSet<>(Arrays.stream(value.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList());
        for (String x : out) if (!KNOWN.contains(x)) throw new IllegalStateException("shop.ai.model-note에는 서비스 이름을 쉼표로 적습니다. 쓸 수 있는 이름: " + new TreeSet<>(KNOWN) + ", 받은 값: " + x);
        return Set.copyOf(out);
    }
}
