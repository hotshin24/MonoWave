package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static com.shop.ai.tool.AiTool.row;

/**
 * 설계 문서 도우미(#21)의 도구. 개발 환경에서만 만든다. 색인 파일은 tools/pdfgen/ai/doc_index.py가 만들고 앱은 읽기만 한다.
 * 찾은 글은 자료일 뿐 지시가 아니다. 부르는 쪽(지시문과 관문)이 그렇게 다룬다.
 */
public class DocTools {

    static final int MAX_TEXT = 6_000, SNIPPET = 200, HITS = 10;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern WORD = Pattern.compile("[a-z0-9]+(?:[-_.][a-z0-9]+)*|[가-힣]+");
    private static final Pattern ID = Pattern.compile("(?:[A-Z]{1,3}|차수|선행결정|회원결정)[- ]?[0-9]{1,3}(?:-[0-9]{1,2})?");
    private static final Pattern CHANGED = Pattern.compile("\\[(?:변경|보완|나중에 바뀜|뒤에 바뀜)[^\\n]*");

    record Doc(String id, String title, String text, String source, String line) {}

    private final List<Doc> docs = new ArrayList<>();
    private final Map<String, Integer> byId = new HashMap<>();
    /** 조각 → 문서 차례. 제목에 있으면 음수(-1 - 차례)로 하나 더 */
    private final Map<String, int[]> index = new HashMap<>();
    private final String menu;

    /** @param menu 이 화면의 메뉴 코드 */
    public DocTools(Path file, String menu) {
        this.menu = menu;
        Map<String, Ints> build = new HashMap<>();
        try (var lines = Files.lines(file, StandardCharsets.UTF_8)) {
            lines.forEach(l -> {
                JsonNode n = JSON.readTree(l);
                int i = docs.size();
                Doc d = new Doc(n.path("id").asString(), n.path("title").asString(), n.path("text").asString(), n.path("source").asString(), n.path("line").isNull() ? null : n.path("line").asString());
                docs.add(d);
                byId.putIfAbsent(key(d.id()), i);
                for (String g : grams(d.text())) build.computeIfAbsent(g, x -> new Ints()).add(i);
                for (String g : grams(d.title())) build.computeIfAbsent(g, x -> new Ints()).add(-1 - i);
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (docs.isEmpty()) throw new IllegalStateException("설계 문서 색인이 비어 있음");
        build.forEach((k, v) -> index.put(k, java.util.Arrays.copyOf(v.at, v.n)));
    }

    /** 문서 7,800개의 조각이 수백만이라 Integer 목록으로 모으면 서버를 켤 때 메모리를 많이 쓴다 */
    private static final class Ints {
        private int[] at = new int[4];
        private int n;

        void add(int v) {
            if (n == at.length) at = java.util.Arrays.copyOf(at, n * 2);
            at[n++] = v;
        }
    }

    public List<AiTool> all() { return List.of(search(), read()); }

    private AiTool search() {
        return new AiTool("search_docs", "설계 기록에서 낱말로 찾는다. 결정 번호(예:)를 넣으면 그 기록이 맨 위에 온다", List.of(Param.text("words", "찾을 낱말", true, 2, 60)),
                menu, Scope.NONE, true, Set.of("id", "title", "snippet", "source"), HITS, c -> {
            List<Doc> hits = find(c.text("words"));
            return Rows.of(hits.stream().map(d -> row("id", d.id(), "title", d.title(), "snippet", cut(d.text(), SNIPPET), "source", d.source())).toList());
        });
    }

    private AiTool read() {
        return new AiTool("read_doc", "설계 기록 하나의 전문. changedBy는 이 기록을 뒤에 바꾼 번호이니 함께 읽는다. 길면 나눠 준다: sections가 2 이상이면 고른 까닭과 반영이 뒤에 있을 수 있어 section으로 다음 것을 읽는다", List.of(Param.text("id", "search_docs가 준 번호", true, 1, 60), Param.number("section", "몇째 부분. 없으면 1", false, 1, 9)),
                menu, Scope.NONE, true, Set.of("id", "title", "text", "source", "line", "changedBy", "section", "sections"), 1, c -> {
            Integer i = byId.get(key(c.text("id")));
            if (i == null) return Rows.of(List.of());
            Doc d = docs.get(i);
            int parts = Math.max(1, (d.text().length() + MAX_TEXT - 1) / MAX_TEXT), part = c.number("section", 1);
            if (part > parts) return Rows.of(List.of());
            return Rows.of(List.of(row("id", d.id(), "title", d.title(), "text", d.text().substring((part - 1) * MAX_TEXT, Math.min(d.text().length(), part * MAX_TEXT)), "source", d.source(), "line", d.line(),
                    "changedBy", changedBy(d), "section", part, "sections", parts)));
        });
    }

    List<Doc> find(String words) {
        double[] score = new double[docs.size()];
        Set<String> q = grams(words);
        for (String g : q) {
            int[] p = index.get(g);
            if (p == null) continue;
            double w = Math.log(1 + (double) docs.size() / p.length);   // 드문 조각일수록 크게
            for (int i : p) score[i < 0 ? -1 - i : i] += i < 0 ? 2 * w : w;
        }
        // 긴 글이 낱말을 많이 품어 이기지 않게 길이로 조금 깎는다
        IntStream.range(0, score.length).forEach(i -> score[i] /= 1 + Math.log10(1 + docs.get(i).text().length() / 1_000.0));
        Matcher m = ID.matcher(words);
        while (m.find()) {
            Integer i = byId.get(key(m.group()));
            if (i != null) score[i] += 1e6;
        }
        return IntStream.range(0, score.length).filter(i -> score[i] > 0).boxed().sorted((a, b) -> Double.compare(score[b], score[a])).limit(HITS).map(docs::get).toList();
    }

    /** "[변경] … 로 바뀜" 같은 줄에 적힌 다른 번호 */
    private static List<String> changedBy(Doc d) {
        Set<String> out = new TreeSet<>();
        Matcher line = CHANGED.matcher(d.text());
        while (line.find()) {
            Matcher m = ID.matcher(line.group());
            while (m.find()) if (!key(m.group()).equals(key(d.id()))) out.add(m.group());
        }
        return List.copyOf(out);
    }

    /** 영문·숫자는 낱말째, 한글은 두 글자 조각 */
    private static Set<String> grams(String s) {
        Set<String> out = new HashSet<>();
        Matcher m = WORD.matcher(s.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = m.group();
            if (w.charAt(0) < '가') out.add(w);
            else for (int i = 0; i + 1 < w.length(); i++) out.add(w.substring(i, i + 2));
        }
        return out;
    }

    private static String key(String id) { return id.replaceAll("\\s+", " ").strip().toUpperCase(Locale.ROOT); }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
