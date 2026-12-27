package com.shop.ai.agent;

import com.shop.ai.agent.ReviewLooks.Look;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 질문 안에 적은, 아직 올리지 않은 문구 (표시·광고 질문). 도구는 저장된 상품의 글만 읽으므로 이 문구는 서버가 직접 살핀다: 모델이 아무것도 고르지 않아도 낱말표가 찾은 말과 볼 자료는 답에 있다.
 * 낱말표에 없는 말은 모델이 뜻을 읽고 고른다. 어느 쪽도 법을 어겼다거나 써도 된다고 말하지 않는다
 */
final class AskedCopy {

    private static final int MAX = 200;
    private static final Pattern QUOTED = Pattern.compile("[“\"「『]([^“”\"「」『』]{2," + MAX + "})[”\"」』]|(?<![\\p{L}\\p{N}])[‘']([^‘’']{2," + MAX + "})[’'](?![A-Za-z])");
    /** 따옴표 없이: "국내 최저가라고 써도 돼?" */
    private static final Pattern BARE = Pattern.compile("^(?:.*[.!?]\\s+)?(.{2," + MAX + "}?)(?:이)?(?:라고|라는 ?(?:말|문구|표현)(?:을|를)?) ?(?:쓰|써|적|넣|올|걸|내보내|해도)");
    private static final Pattern ASKS = Pattern.compile("(?:써|적어|넣어|올려|걸어|내보내|해)도|(?:쓰|적으|넣으|올리|걸)면|(?:문구|표현|말|글|카피|광고)[가-힣]* ?(?:인지|야|어때|괜찮|봐|점검|검토|확인|살펴|고쳐|문제)|괜찮|되는지|되나|되는 ?거|될까|돼|봐 ?(?:줘|주)|점검|검토|살펴|어때|문제");
    /** 저장된 글에서 찾아 달라는 말. 이때 따옴표 안은 찾을 말이다 */
    private static final Pattern FINDS = Pattern.compile("찾아|(?:쓴|쓰인|적힌|적은|들어간|들어 ?있는|있는|나오는) ?(?:[가-힣]+ ){0,2}(?:상품|글|문장|곳|것|데)|(?:어느|어떤|무슨) ?상품|상품 ?(?:있|중|가운데)|몇 ?(?:개|건)");

    /** 모델에 보낸 글은 앞 대화와 "[지금 …]" 머리로 시작한다. 이번 질문만 본다 */
    private static final Pattern BEFORE = Pattern.compile("(?s)^.*\\[지금 [^\\]]*]\\s*");

    private AskedCopy() {}

    /** 살펴 달라는 문구. 없으면 null */
    static String of(String question) {
        if (question == null) return null;
        question = BEFORE.matcher(question).replaceFirst("");
        if (FINDS.matcher(QUOTED.matcher(question).replaceAll(" ")).find()) return null;
        List<String> l = new ArrayList<>();
        for (Matcher m = QUOTED.matcher(question); m.find(); ) l.add((m.group(1) != null ? m.group(1) : m.group(2)).strip());
        if (!l.isEmpty()) return ASKS.matcher(QUOTED.matcher(question).replaceAll(" ")).find() ? String.join(" / ", l) : null;
        Matcher m = BARE.matcher(question.strip());
        return m.find() ? m.group(1).strip() : null;
    }

    private static final Map<String, String> TO_SEE = Map.of("효능", "시험 성적서나 인증서", "기능", "시험 성적서나 인증서", "보증", "보증하는 범위와 조건을 적은 안내", "최상급", "비교한 대상과 조사한 날이 있는 자료", "비교", "비교한 곳, 비교한 날, 그날의 가격이 있는 자료", "환경", "환경 인증서와 상품 고시의 소재");
    private static final Map<String, Look> LOOK = Map.of("효능", Look.EVIDENCE, "기능", Look.EVIDENCE, "보증", Look.PERIOD, "최상급", Look.BASIS, "비교", Look.BASIS, "환경", Look.EVIDENCE);

    /** 낱말표가 찾은 말마다 한 줄. 같은 말은 한 번 */
    static List<String> lines(String question) {
        String copy = of(question);
        if (copy == null) return List.of();
        Map<String, String> found = new LinkedHashMap<>();
        for (Map<String, Object> r : CopyCheck.scan(Map.of("물으신 문구", copy))) found.putIfAbsent(r.get("word").toString().strip(), r.get("group").toString());
        if (found.isEmpty()) return List.of("물으신 문구에서 서버의 낱말표로 찾은 말은 없습니다. 문제가 없다는 뜻은 아닙니다.");
        List<String> out = new ArrayList<>(List.of("물으신 문구에서 확인할 말 " + found.size() + "개를 찾았습니다."));
        found.forEach((word, group) -> out.add("\"" + word + "\" (" + group + "): " + LOOK.get(group).sentence + " 볼 자료: " + TO_SEE.get(group) + "."));
        return out;
    }
}
