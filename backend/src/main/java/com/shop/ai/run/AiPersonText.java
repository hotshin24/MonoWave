package com.shop.ai.run;

import java.util.Collection;
import java.util.Comparator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자가 적은 글에서 사람을 가리키는 말을 가린다. 휴대폰, 이메일, 비밀번호, 주소는 엔진이 이미 가리므로(AiPhoneNumber, AiPrivateText) 여기서는 그 밖의 것만 본다.
 * <ul><li>우리 관리자의 로그인 아이디와 이름: DB의 값과 같은 것 모두</li><li>접속 주소(IPv4, IPv6)</li><li>"김하늘 님", "박서준씨"처럼 부르는 말이 붙은 이름</li></ul>
 * <p>부르는 말이 없는 고객의 이름은 글만으로 알 수 없어 남는다.
 */
final class AiPersonText {

    static final String ADMIN = "[관리자]", IP = "[접속 주소]", PERSON = "[이름]";

    private static final Pattern IPV4 = Pattern.compile("(?<![0-9.])(?:(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])[.]){3}(?:25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(?![0-9]|[.][0-9])"),
            IPV6 = Pattern.compile("(?i)(?<![0-9a-z:])(?=[0-9a-f:]*::|(?:[0-9a-f]{1,4}:){7})[0-9a-f:]{3,39}(?![0-9a-z:])"),
            CALLED = Pattern.compile("(?<![가-힣])(?!고객|회원|관리자|담당자|사장|팀장|대표|손님|선생|부장|차장|과장|점장|이용자|사용자|주문자|예약자|어머|어르신|나머지)[김이박최정강조윤장임한오서신권황안송류유전홍고문양손배백허남심노하곽성차주우구민진지엄채원천방공현함변염여추도소석선설마길연위표명기반왕금옥육인맹제모나라탁국은편용예봉태목형피복어][가-힣]{1,3} ?(?:님|씨)(?![가-힣]{2})");

    private AiPersonText() {}

    /** 접속 주소만 가린 글. 접속 주소의 숫자를 전화번호나 계좌번호로 보고 질문을 거절하지 않게 접수할 때도 쓴다 */
    static String address(String text) { return IPV6.matcher(IPV4.matcher(text).replaceAll(Matcher.quoteReplacement(IP))).replaceAll(Matcher.quoteReplacement(IP)); }

    static String hide(String text, Collection<String> admins) {
        String s = address(text);
        // 긴 것부터: 다른 이름의 일부인 짧은 이름이 먼저 바뀌지 않게
        for (String a : admins.stream().filter(x -> x != null && x.strip().length() > 1).distinct().sorted(Comparator.comparingInt(String::length).reversed()).toList()) {
            // 영문 아이디는 다른 낱말의 일부가 아닐 때만, 이름은 조사가 바로 붙으므로 앞만 본다
            String edge = a.chars().allMatch(c -> c < 128) ? "(?<![A-Za-z0-9._-])%s(?![A-Za-z0-9_-]|[.][A-Za-z0-9])" : "(?<![가-힣])%s";
            s = Pattern.compile(edge.formatted(Pattern.quote(a)), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(s).replaceAll(Matcher.quoteReplacement(ADMIN));
        }
        return CALLED.matcher(s).replaceAll(Matcher.quoteReplacement(PERSON));
    }
}
