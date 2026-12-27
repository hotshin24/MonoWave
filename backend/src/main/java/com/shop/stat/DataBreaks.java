package com.shop.stat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 검수용으로 만든 자료의 경계. 이 날부터 만든 방법이 달라져, 그 앞뒤의 차이가 실제 변화가 아니다.
 * 설정(shop.stat.data-breaks)이 비면 아무 일도 하지 않는다. 숫자는 바꾸지 않고 안내만 붙인다.
 */
public final class DataBreaks {

    public static final String CONDITION = "dataNote";

    private record Break(LocalDate from, String text) {}

    private final List<Break> breaks;

    private DataBreaks(List<Break> breaks) { this.breaks = breaks; }

    /** "2026-12-20=안내 글;2026-12-13=안내 글". 잘못 적으면 켜지지 않는다: 안내가 빠진 채 발표하는 것보다 낫다 */
    public static DataBreaks parse(String s) {
        List<Break> l = new ArrayList<>();
        for (String one : (s == null ? "" : s).split(";")) {
            if (one.isBlank()) continue;
            int at = one.indexOf('=');
            if (at < 0 || one.substring(at + 1).isBlank()) throw new IllegalArgumentException("shop.stat.data-breaks는 날짜=안내 글을 ;로 잇는다");
            l.add(new Break(LocalDate.parse(one.substring(0, at).strip()), one.substring(at + 1).strip()));
        }
        l.sort(java.util.Comparator.comparing(Break::from));
        return new DataBreaks(List.copyOf(l));
    }

    /** 이 기간 안에 경계가 있으면 그 안내. 경계의 날부터 시작하거나 그 전날에 끝나면 한쪽뿐이라 없다 */
    public String note(LocalDate from, LocalDate to) {
        String s = breaks.stream().filter(b -> from.isBefore(b.from()) && !to.isBefore(b.from())).map(Break::text).distinct().collect(Collectors.joining(" "));
        return s.isEmpty() ? null : s;
    }
}
