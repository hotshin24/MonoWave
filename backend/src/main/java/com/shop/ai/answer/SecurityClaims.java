package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 보안 분석의 답에서 서버가 지키는 것. 글은 모델이 쓰고 숫자는 {@link AiAnswerReader}가 이미 맞댔다. 여기서는 세 가지만 본다.
 * <ol>
 * <li>침해나 공격이라고 정하거나, 안전하다고 보증하거나, 위험의 높낮이를 매긴 문장을 뺀다: 정해 둔 기준이 없고 사람이 정할 일이다.</li>
 * <li>기준을 넘은 신호와 확인하지 못한 영역은 언제나 확인할 점에 붙인다: 이름만 말하고 기준을 넘었다는 말은 빠뜨릴 수 있어, 모델이 말했는지로 정하지 않는다 (-01).</li>
 * <li>아무것도 조회하지 않은 답이면 그렇다고 붙인다.</li>
 * </ol>
 */
public final class SecurityClaims {

    static final String OVER = "기준을 넘음", UNCHECKED = "확인하지 못함", REMOVED = "침해 여부나 안전을 단정한 문장",
            NOT_READ = "이번 답은 보안 기록을 조회하지 않았습니다. 이상이 없다는 뜻이 아닙니다";

    private static final Pattern CLAIM = Pattern.compile("(?:침해|해킹|유출|탈취|도용|공격|침입)(?:이|가|을|를|으로|로)? ?(?:[가-힣]{0,6} ?)?(?:입니다|이에요|당했|당한|됐|되었|된 것|확정|확실|분명|발생했|일어났|시도했|있었습니다|받았|받고 있)"
            + "|안전(?:합니다|한 상태|해요)|안심(?:하|해)|(?:이상|문제|위협|위험)(?:은|이|가|는|도)? ?(?:전혀 |하나도 )?없(?:습니다|어요|는 상태|다고)|정상(?:입니다|적으로 (?:운영|관리)|적인 상태)"
            + "|(?:위험도|심각도|위험 수준)(?:는|은|가)? ?(?:매우 |아주 )?(?:높|낮|중간|보통|심각)|(?:매우|아주|상당히) (?:위험|심각)");
    private static final Pattern NOT_SAID = Pattern.compile("(?:수 없|수는 없|알기 어렵|(?:뜻|말|의미)(?:이|은|가|는)? 아[니닙]|(?:단정|판단|확정|구분)하지 (?:않|못)|인지(?:는)? |여부|(?:았|었|했|됐)는지)");

    private static final Pattern CLAUSE = Pattern.compile("(?<=지만|으나|는데|인데|니까|므로|어서|아서|이며|하며|이고|하고|[,;:·])\\s*");

    private SecurityClaims() {}

    public static AiAnswer keep(AiAnswer a, Map<String, Outcome> evidence) {
        if (a == null) return null;
        List<String> missing = new ArrayList<>(a.missingParts()), points = new ArrayList<>(a.checkPoints().stream().filter(p -> !claims(p)).toList());
        String text = said(a.text());
        if (!text.equals(a.text().strip()) || points.size() < a.checkPoints().size()) missing.add(REMOVED);
        List<Outcome> read = evidence.values().stream().filter(o -> o.ok() && o.tool().startsWith("security_")).toList();
        for (Outcome o : read) for (Map<String, Object> r : o.rows()) {
            String name = Objects.toString(r.get("name"), "");
            if (name.isEmpty()) continue;
            String add = OVER.equals(r.get("verdict")) ? "기준을 넘은 것: " + name + " " + String.format("%,d", ((Number) r.get("count")).longValue()) + Objects.toString(r.get("unit"), "건")
                    : UNCHECKED.equals(r.get("verdict")) ? "확인하지 못한 것: " + name + " (" + r.get("basis") + ")" : null;
            if (add != null && !points.contains(add)) points.add(add);
        }
        if (read.isEmpty()) points.addFirst(NOT_READ);
        if (text.isEmpty()) text = "이 자료로 정할 수 없는 말만 있어 답에서 뺐습니다. 아래의 확인할 점을 봐 주세요.";
        return new AiAnswer(text, a.tables(), a.links(), List.copyOf(points), a.drafts(), a.products(), a.sources(), missing.stream().distinct().toList(), a.search(), a.choices(), a.actions(), a.pending(), a.imageFeatures(), a.outfit(), a.meeting(), a.picks(), a.execution(), a.note());
    }

    /** 정해 말한 문장만 빼고 줄의 모양은 그대로 둔다 */
    private static String said(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.strip().split("\n", -1)) {
            String kept = java.util.Arrays.stream(line.split("(?<=[.!?])\\s+")).filter(x -> !claims(x)).collect(java.util.stream.Collectors.joining(" "));
            if (!kept.isBlank() || line.isBlank()) lines.add(kept);
        }
        return String.join("\n", lines).strip();
    }

    /** 한 문장을 마디로 나눠, 어느 마디라도 정해 말했으면 문장을 뺀다. 유보하는 말이 같은 문장의 다른 마디에 있다고 단정이 남지 않게 한다 (-02) */
    static boolean claims(String sentence) { return CLAUSE.splitAsStream(sentence).anyMatch(c -> CLAIM.matcher(c).find() && !NOT_SAID.matcher(c).find()); }
}
