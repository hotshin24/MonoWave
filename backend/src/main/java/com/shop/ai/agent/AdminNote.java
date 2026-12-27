package com.shop.ai.agent;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;






public final class AdminNote {

    private static final Pattern SENTENCE = Pattern.compile("(?<=[.!?。])\\s+|\\R+"), HIDDEN = Pattern.compile("[\\p{Cf}\\p{Cc}&&[^\\n\\r]]"), CODE = Pattern.compile("(?<![A-Za-z0-9])[A-Z]{2,}(?=[A-Z0-9-]*[0-9])[A-Z0-9]*(?:-[A-Z0-9]+)*(?![A-Za-z0-9])");
    private static final int MAX = 400;

    private static final List<Pattern> NEVER = List.of(
            // 수. 값, 건수, 비율, 날짜는 서버의 문장과 표가 말한다
            Pattern.compile("[\\p{N}%₩$]|(?<![가-힣])(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉|열) ?(?:가지|개|건|곳|번|배|명|줄|상품|요청)|절반|대부분|퍼센트|[일이삼사오육칠팔구십백천]+만 ?원"),
            // 결정. "승인 전에 확인"처럼 결정하는 때를 말하는 것은 남긴다
            Pattern.compile("(?:승인|반려|결재|허용|거절|통과|보류|철회|취소|삭제|게시|판매)(?:을|를|은|는|이|가|도)? ?(?:해도|하셔도|하세요|하십시오|하시면|하는 ?(?:것|게|편)|해야|하지 ?(?:마|않)|할 ?(?:수|만|필요)|시켜|되어야|돼야|가능|권|추천|좋|마땅|바랍|부탁|해 ?주)"),
            Pattern.compile("(?:그대로|이대로|바로|즉시) ?(?:진행|두|올|승인|반려|처리|써|사용)|진행(?:해도|하세요|하셔도|하는 ?것)|권(?:합|해 ?드|장|고)|추천(?:합|드)"),
            // 법과 안전의 단정
            Pattern.compile("위반|위법|불법|합법|적법|법(?:을|에|이|상|적|률|령)(?![가-힣])|법적|처벌|과태료|과징금|벌금|허위|거짓|기만|사기|부당(?!한 ?지)"),
            Pattern.compile("문제(?:가|는|도|될 ?것|될 ?게)? ?(?:없|안 ?되|되지 ?않)|이상(?:이|은)? ?없|괜찮|안전(?:합|하|한)|적절(?:합|하|한)|타당(?:합|하|한)|정상(?:입|이|적)|충분(?:합|하|히|한)|위험(?:이|은)? ?없|(?:걱정|염려)(?:할|하)?"),
            // 하지 않은 일
            Pattern.compile("(?:승인|반려|저장|수정|변경|삭제|취소|철회|등록|반영|전송|발송|전달|요청|예약|게시|처리|완료|조치|적용|기록)(?:을|를)? ?(?:했|하였|해 ?(?:두|놓|드렸)|완료(?:했|됐|되었)|시켰|하겠|할게|해 ?드리)"),
            // 앞날의 장담
            Pattern.compile("(?:늘|오르|줄|떨어지|팔리|증가하|감소하|개선되|좋아지|나빠지|손해|이익)[가-힣]* ?(?:것입니다|겁니다|게 ?됩니다|수밖에)|반드시|확실|틀림없|무조건|절대|보장|언제나|항상"),
            // 주소, 꾸밈 글자, 사람
            Pattern.compile("https?:|www\\.|[<>{}\\[\\]`@|\\\\]|(?:님|씨|담당자|작성자|요청자)(?:이|가|은|는|의) ?(?:잘못|실수|탓|고의)"));

    private AdminNote() {}

    /** 남길 문장을 이은 글. 없으면 null */
    public static String kept(String said, Collection<Outcome> evidence) {
        if (said == null || said.isBlank() || evidence.stream().noneMatch(Outcome::ok)) return null;
        Set<String> known = new HashSet<>();
        for (Outcome o : evidence) if (o.ok()) {
            for (Map<String, Object> r : o.rows()) codes(r, known);
            codes(o.summary(), known);
        }
        List<String> out = new ArrayList<>();
        int n = 0;
        for (String s : SENTENCE.split(HIDDEN.matcher(Normalizer.normalize(said, Normalizer.Form.NFKC)).replaceAll(""))) {
            String t = s.strip();
            if (t.isEmpty() || !fine(t, known)) continue;
            if (n + t.length() > MAX) break;
            n += t.length();
            out.add(t);
        }
        return out.isEmpty() ? null : String.join(" ", out);
    }

    private static void codes(Map<String, Object> r, Set<String> out) {
        for (String k : List.of("styleNo", "requestNo")) if (r.get(k) != null) out.add(r.get(k).toString());
    }

    private static boolean fine(String s, Set<String> known) {
        for (Matcher m = CODE.matcher(s); m.find(); ) if (!known.contains(m.group())) return false;   // 읽지 않은 상품과 요청
        String rest = CODE.matcher(s).replaceAll(" ");
        return rest.chars().anyMatch(c -> c >= '가' && c <= '힣') && NEVER.stream().noneMatch(p -> p.matcher(rest).find());
    }
}
