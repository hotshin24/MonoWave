package com.shop.ai.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 답을 검사하며 뺀 문장과 뺀 검사의 이름. 맞는 문장을 잘못 뺐는지 사람이 보려는 것이고 판단과 답에는 아무 영향이 없다.
 * 받을 곳({@link #to})이 없으면 아무것도 모으지 않는다. 받을 곳은 시험대의 서버에서만 정한다 (com.shop.ai.run.AiDroppedLog).
 */
public final class Dropped {

    /** @param text 뺀 문장. 고객 도우미의 것이면 null */
    public record Line(String check, String text) {}

    public interface Sink {
        void write(long runId, String agent, List<Line> lines);
    }

    private static volatile Sink sink;
    private static final ThreadLocal<List<Line>> NOW = new ThreadLocal<>();

    private Dropped() {}

    /** null이면 끈다 */
    public static void to(Sink s) { sink = s; }

    /** 이 실행의 답을 검사하는 동안만 모은다 */
    public static <T> T during(long runId, String agent, boolean forAdmin, Supplier<T> read) {
        begin();
        try {
            return read.get();
        } finally {
            end(runId, agent, forAdmin);
        }
    }

    public static void begin() { if (sink != null) NOW.set(new ArrayList<>()); }

    /** 고객의 글은 켜져 있어도 검사의 이름만 남긴다 */
    public static void end(long runId, String agent, boolean forAdmin) {
        List<Line> lines = NOW.get();
        NOW.remove();
        Sink s = sink;
        if (s != null && lines != null) send(s, runId, agent, forAdmin ? lines : lines.stream().map(l -> new Line(l.check(), null)).toList());
    }

    /** 회의의 종합에서 남지 않은 줄. 수나 할 수 없는 말 때문이면 그 검사도 앞에 따로 남아 있다 */
    static final String SYNTHESIS = "MeetingSynthesis (종합의 줄)";

    /** @param raw 총괄이 쓴 답 @param kept 보인 종합 */
    public static void synthesis(String raw, AiAnswer.Synthesis kept) {
        if (NOW.get() == null || raw == null) return;
        List<String> left = new ArrayList<>();
        if (kept != null) {
            kept.findings().forEach(f -> left.add(flat(f.text())));
            kept.actions().forEach(a -> left.add(flat(a.text())));
        }
        try {
            tools.jackson.databind.JsonNode a = AiAnswerReader.JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
            for (String list : List.of("findings", "actions")) for (tools.jackson.databind.JsonNode x : a.path(list)) if (!left.contains(flat(x.path("text").asString("")))) line(SYNTHESIS, x.path("text").asString(""));
        } catch (tools.jackson.core.JacksonException e) {
            line(SYNTHESIS, "읽을 수 없는 답");
        }
    }

    private static void send(Sink s, long runId, String agent, List<Line> lines) {
        if (lines.isEmpty()) return;
        try {
            s.write(runId, agent, List.copyOf(lines));
        } catch (RuntimeException e) {
            // 기록하지 못했다고 답을 잃지 않는다
        }
    }

    static void line(String check, String text) {
        List<Line> l = NOW.get();
        if (l != null && text != null && !text.isBlank()) l.add(new Line(check, text.strip()));
    }

    static void step(String check, String before, String after) { step(x -> check, before, after); }

    /** 앞의 글에 있고 뒤의 글에 없는 문장마다 하나 */
    static void step(Function<String, String> check, String before, String after) {
        if (NOW.get() == null || before.equals(after)) return;
        String left = flat(after);
        for (String s : before.split("(?<=[.!?。])\\s+|\\n")) if (!s.isBlank() && !left.contains(flat(s))) line(check.apply(s), s);
    }

    private static String flat(String s) { return s.replaceAll("\\s+", ""); }
}
