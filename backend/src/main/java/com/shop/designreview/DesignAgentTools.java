package com.shop.designreview;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.DocTools;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.env.ShopEnvironment;
import com.shop.designreview.ReviewFiles.Finding;
import com.shop.designreview.ReviewFiles.Loaded;
import com.shop.designreview.ReviewFiles.Result;
import com.shop.designreview.ReviewFiles.Usage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.shop.ai.tool.AiTool.row;

/**
 * 설계·아키텍처 검토 도우미(#21)의 도구 여섯 (6장). 모두 읽기이고, 메뉴 권한이 있어도 최고 관리자가 아니면 거절한다.
 * 업무 자료는 읽지 않는다: 설계 기록의 색인, 규칙 검사의 결과 파일, 이 서버가 쓰는 DB의 구조(INFORMATION_SCHEMA), 커밋된 소스만 본다.
 * 색인이 없거나 운영 환경이면 도구가 하나도 없고 도우미도 없다.
 */
@Component
public class DesignAgentTools {

    private static final Logger log = LoggerFactory.getLogger(DesignAgentTools.class);
    static final String MENU = "SYS_AI";
    private static final String TABLE = "[A-Z][A-Z0-9_]{2,63}", UNSAID = "규칙 검사가 찾지 못했다는 것은 안전하다거나 문제가 없다는 뜻이 아니다. 규칙에 없는 결함은 0건이어도 있을 수 있다.";
    /** 한 질문에 모델로 갈 수 있는 소스의 줄 수 */
    static final int CODE_LINES = 120;
    private static final int AROUND = 40;
    /** 값이 적힌 줄은 통째로 뺀다. 시험용 값이어도 가리지 않고 뺀다 */
    private static final Pattern SECRET = Pattern.compile("(?i)(?:password|passwd|secret|api[-_]?key|token|credential|private[-_]?key)\\w*[\"']?\\s*[:=]\\s*[\"'][^\"'$]{4,}|sk-ant-|ghp_|AKIA|-----BEGIN");
    /** 소스를 보여도 되는 곳. 목록에 없으면 보이지 않는다. 암호화와 로그인 코드, 설정 파일은 안에 있어도 뺀다 */
    private static final List<String> CODE = List.of("backend/src/main/java/com/shop/", "backend/src/main/resources/mapper/", "db/migration/", "tools/pdfgen/"),
            CLOSED = List.of("backend/src/main/java/com/shop/common/crypto/", "backend/src/main/java/com/shop/common/security/", "backend/src/main/java/com/shop/admin/web/", "backend/src/main/java/com/shop/admin/service/AdminAuth", "backend/src/main/java/com/shop/admin/service/AdminSession", "backend/src/main/java/com/shop/admin/service/AdminPassword",
            "backend/src/main/java/com/shop/member/", "backend/src/main/resources/mapper/member/", "backend/src/main/resources/mapper/admin/", "tools/pdfgen/interview");

    private final AdminAuthorization authz;
    private final JdbcTemplate jdbc;
    private final ReviewFiles files;
    private final Path code;
    private final Set<String> hidden;
    private final List<AiTool> tools;

    public DesignAgentTools(AdminAuthorization authz, JdbcTemplate jdbc, ObjectProvider<ReviewFiles> files, ObjectProvider<DesignReviewProperties> props, Environment env,
                            @Value("${shop.design-review.docs-file:}") String docsFile, @Value("${shop.design-review.code-dir:}") String codeDir, @Value("${shop.design-review.agent-tools:DOCS}") String agentTools) {
        this.authz = authz;
        this.jdbc = jdbc;
        this.files = files.getIfAvailable();
        DesignReviewProperties p = props.getIfAvailable();
        this.hidden = hidden(p == null || p.dir() == null ? null : p.dir().resolve("hidden.txt"));
        this.code = codeDir.isBlank() ? null : Path.of(codeDir).toAbsolutePath().normalize();
        this.tools = ShopEnvironment.of(env) == ShopEnvironment.PRODUCTION || docsFile.isBlank() ? List.of() : open(docsFile, agentTools.equals("ALL"));
    }

    /** 이 서버에서 도우미를 둘 수 있는가 */
    public boolean ready() { return !tools.isEmpty(); }

    public List<AiTool> all() { return tools; }

     
    private List<AiTool> open(String docsFile, boolean all) {
        List<AiTool> out = new ArrayList<>();
        try {
            out.addAll(new DocTools(approved(docsFile), MENU).all());
        } catch (RuntimeException | IOException e) {   // 자료 하나 때문에 쇼핑몰이 뜨지 않으면 안 된다
            log.error("설계 기록 색인을 읽지 못해 설계 검토 도우미를 두지 않음: {}", e.getClass().getSimpleName());
            return List.of();
        }
        if (all) out.add(tableFacts());
        // 공개하지 않는 결함의 목록이 없으면 무엇을 빼야 하는지 모르므로 결함과 코드의 자리를 내지 않는다
        if (all && files != null && hidden != null) {
            out.add(findings());
            out.add(usages());
            if (code != null && Files.isDirectory(code)) out.add(readCode());
        }
        log.info("설계 검토 도우미의 도구 {}", out.stream().map(AiTool::name).toList());
        return out.stream().map(this::onlySuper).toList();
    }

    /** 검사를 마친 색인인가. "파일의 자리#SHA-256"으로 적으면 지문이 다를 때 도우미를 두지 않는다. 업체로 나가는 글이라 검사 뒤에 바뀐 파일을 쓰면 안 된다 */
    private static Path approved(String docsFile) throws IOException {
        int at = docsFile.lastIndexOf('#');
        Path file = Path.of(at < 0 ? docsFile : docsFile.substring(0, at));
        if (at >= 0 && !sha256(file).equalsIgnoreCase(docsFile.substring(at + 1).strip())) throw new IllegalStateException("검사를 마친 색인이 아님");
        return file;
    }

    private static String sha256(Path file) throws IOException {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private AiTool onlySuper(AiTool t) {
        return new AiTool(t.name(), t.description(), t.params(), t.menu(), t.scope(), t.readOnly(), t.fields(), t.maxRows(), c -> {
            if (!(c.subject() instanceof AiSubject.Admin a) || !authz.isSuperAdmin(a.adminUserId())) throw new AiTool.NotPermitted();
            return t.query().run(c);
        });
    }

    /** 표 하나의 칸, 외래 키, 색인, 검사 규칙. 이 서버가 지금 쓰는 DB의 구조라 문서가 아니라 실제다 */
    private AiTool tableFacts() {
        return new AiTool("table_facts", "표 하나의 실제 구조. 표와 칸이 지금 어떻게 생겼는지, 무엇과 이어지는지 볼 때 쓴다. rows는 칸(kind=COLUMN), 외래 키(FK), 색인(INDEX), 검사 규칙(CHECK)이고 meaning은 설계의 설명이다. 이 서버의 DB에서 읽는다. 이름을 모르면 이름의 일부로 찾는다. 그러면 비슷한 표를 kind=TABLE로 준다",
                List.of(Param.no("table", "표의 이름이나 그 일부. 영문 대문자", true, TABLE)), MENU, Scope.NONE, true, Set.of("kind", "name", "shape", "nullable", "meaning", "refersTo", "table", "label", "columnCnt"), 200, c -> {
            String name = c.code("table");
            // 뺀 표와 없는 표에 똑같이 답한다. 없다고만 하면 거짓이 되고, 뺐다고 하면 무언가 있다는 것이 드러난다
            List<Map<String, Object>> t = hidden(name, null) ? List.of() : jdbc.queryForList("SELECT TABLE_NAME N, TABLE_COMMENT C FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", name);
            if (t.isEmpty()) {
                List<Map<String, Object>> near = jdbc.queryForList("SELECT TABLE_NAME N, TABLE_COMMENT C FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND LOCATE(?, TABLE_NAME) > 0 ORDER BY TABLE_NAME LIMIT 20", name);
                List<Map<String, Object>> some = near.stream().filter(r -> !hidden((String) r.get("N"), null)).map(r -> row("kind", "TABLE", "name", r.get("N"), "meaning", cut(r.get("C"), 200))).toList();
                return new Rows(some, some.size(), row(), row("table", name, "note", "이 이름으로 답할 수 있는 표가 없다. 표가 없거나, 이 도우미가 답하지 않는 표이거나, 이름이 다를 수 있다. 없는 표라고 단정하지 않는다"));
            }
            List<Map<String, Object>> rows = new ArrayList<>();
            jdbc.queryForList("SELECT COLUMN_NAME N, COLUMN_TYPE T, IS_NULLABLE U, COLUMN_DEFAULT D, GENERATION_EXPRESSION G, COLUMN_COMMENT C FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION", name)
                    .forEach(r -> rows.add(row("kind", "COLUMN", "name", r.get("N"), "shape", r.get("T") + (r.get("D") == null ? "" : " 기본값 " + r.get("D")) + (Objects.toString(r.get("G"), "").isBlank() ? "" : " 계산해서 채움"), "nullable", "YES".equals(r.get("U")), "meaning", cut(r.get("C"), 120))));
            int columns = rows.size();
            jdbc.queryForList("SELECT CONSTRAINT_NAME N, GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) C, MAX(REFERENCED_TABLE_NAME) R FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND REFERENCED_TABLE_NAME IS NOT NULL GROUP BY CONSTRAINT_NAME ORDER BY 1", name)
                    .forEach(r -> rows.add(row("kind", "FK", "name", r.get("N"), "shape", r.get("C"), "refersTo", r.get("R"))));
            jdbc.queryForList("SELECT INDEX_NAME N, MIN(NON_UNIQUE) U, GROUP_CONCAT(COALESCE(COLUMN_NAME, '(계산식)') ORDER BY SEQ_IN_INDEX) C FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? GROUP BY INDEX_NAME ORDER BY 1", name)
                    .forEach(r -> rows.add(row("kind", "INDEX", "name", r.get("N"), "shape", (((Number) r.get("U")).intValue() == 0 ? "겹칠 수 없음 " : "") + r.get("C"))));
            jdbc.queryForList("SELECT k.CONSTRAINT_NAME N, k.CHECK_CLAUSE C FROM information_schema.CHECK_CONSTRAINTS k JOIN information_schema.TABLE_CONSTRAINTS t ON t.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND t.CONSTRAINT_NAME = k.CONSTRAINT_NAME"
                            + " WHERE k.CONSTRAINT_SCHEMA = DATABASE() AND t.TABLE_NAME = ? ORDER BY 1", name)
                    .forEach(r -> rows.add(row("kind", "CHECK", "name", r.get("N"), "shape", cut(Objects.toString(r.get("C"), "").replace("_utf8mb4", "").replace("\\'", "'").replace("`", ""), 300))));
            return new Rows(rows, rows.size(), row("table", name, "label", cut(t.getFirst().get("C"), 400), "columnCnt", columns), row("table", name, "source", "이 서버가 지금 쓰는 DB의 구조"));
        });
    }

    private AiTool findings() {
        return new AiTool("find_findings", "규칙 검사가 문서, DDL, 정책값을 견준 결과. 서로 다른 곳을 물을 때 쓴다. summary는 조건에 맞는 전체를 결과마다 센 수. MISMATCH는 다름, KNOWN은 알고 둔 차이, NOT_CHECKED는 견주지 못함, ERROR는 검사가 돌지 못함. 뒤의 둘은 맞음이 아니다",
                List.of(Param.no("table", "표의 이름", false, TABLE), Param.code("domain", "업무 영역", false, Set.copyOf(DesignReviewService.DOMAINS)), Param.code("area", "검사한 영역", false, ReviewFiles.AREAS),
                        Param.code("result", "결과. 없으면 맞음을 뺀 전부", false, Set.of("MISMATCH", "KNOWN", "NOT_CHECKED", "ERROR"))), MENU, Scope.NONE, true,
                Set.of("id", "area", "table", "column", "item", "result", "designStatus", "foundBy", "note", "evidence", "path", "line", "matchCnt", "mismatchCnt", "knownCnt", "notCheckedCnt", "errorCnt"), 20, c -> {
            Loaded l = loaded();
            String table = c.code("table"), domain = c.code("domain"), area = c.code("area"), result = c.code("result");
            List<Finding> own = l.latest().findings().stream().filter(f -> !hidden(f.table(), null) && f.evidence().stream().noneMatch(e -> hidden(null, (String) e.get("path"))) && !named(f)
                    && (table == null || table.equals(f.table())) && (domain == null || domain.equals(f.domain())) && (area == null || area.equals(f.area()))).toList();
            List<Finding> hit = own.stream().filter(f -> result == null ? f.result() != Result.MATCH : result.equals(f.result().name())).toList();
            return new Rows(hit.stream().limit(20).map(f -> {
                f.evidence().forEach(e -> seen(c, (String) e.get("path")));
                Map<String, Object> at = f.evidence().stream().filter(e -> e.get("path") != null).findFirst().orElse(Map.of());
                return row("id", f.id(), "area", f.area(), "table", f.table(), "column", f.column(), "item", f.item(), "result", f.result().name(), "designStatus", f.designStatus(), "foundBy", f.foundBy(), "note", f.note(),
                        "evidence", f.evidence().stream().map(e -> e.get("side") + ": " + cut(e.get("value"), 200)).collect(Collectors.joining(" / ")), "path", at.get("path"), "line", at.get("line"));
            }).toList(), hit.size(), own.isEmpty() ? row() : row("matchCnt", sum(own, Result.MATCH), "mismatchCnt", sum(own, Result.MISMATCH), "knownCnt", sum(own, Result.KNOWN), "notCheckedCnt", sum(own, Result.NOT_CHECKED), "errorCnt", sum(own, Result.ERROR)),
                    row("table", table, "domain", domain, "area", area, "result", result == null ? "맞음을 뺀 전부" : result, "checkedCommit", l.latest().raw().path("commit").asString(""), "checkedAt", l.latest().raw().path("endedAt").asString(""),
                            "note", (own.isEmpty() ? "이 조건으로 견준 것이 없다. 맞다는 뜻이 아니라 모른다는 뜻이다. " : "") + UNSAID));
        });
    }

    private AiTool usages() {
        return new AiTool("usages", "표나 칸의 이름이 나오는 코드, 화면, 문서의 자리. 바꾸면 어디를 함께 고쳐야 하는지 볼 때 쓴다. exact가 false면 이름만 보고 이은 것이라 다른 칸일 수 있다",
                List.of(Param.no("table", "표의 이름", true, TABLE), Param.no("column", "칸의 이름. 없으면 표 전체", false, TABLE)), MENU, Scope.NONE, true, Set.of("column", "kind", "path", "lines", "exact", "fileCnt"), 30, c -> {
            Loaded l = loaded();
            if (l.latest().usages() == null) throw new IllegalStateException("쓰는 곳 자료가 없음");   // 0건으로 돌려주면 "쓰는 곳이 없다"가 된다
            String table = c.code("table"), column = c.code("column");
            List<Usage> hit = l.latest().usages().stream().filter(u -> table.equals(u.table()) && (column == null || column.equals(u.column())) && !hidden(u.table(), u.path())).toList();
            hit.stream().limit(30).forEach(u -> seen(c, u.path()));
            List<String> blind = new ArrayList<>();
            l.latest().raw().path("blind").path("usages").forEach(b -> blind.add(b.asString()));
            return new Rows(hit.stream().limit(30).map(u -> row("column", u.column(), "kind", u.kind(), "path", u.path(), "lines", u.lines().stream().limit(20).toList(), "exact", u.exact())).toList(), hit.size(),
                    row("fileCnt", hit.stream().map(Usage::path).distinct().count()), row("table", table, "column", column, "checkedCommit", l.latest().raw().path("commit").asString(""), "note", "이름으로 찾았다. 찾지 못하는 곳: " + String.join("; ", blind)));
        });
    }

    /** 이번 질문에서 다른 도구가 준 자리만 연다. 경로를 지어내면 거절한다 */
    private AiTool readCode() {
        return new AiTool("read_code", "소스 파일의 한 곳. 자리만으로 답하기 모자랄 때 읽는다. 이번 질문에서 find_findings나 usages가 준 path만 열 수 있다. 한 질문에 모두 " + CODE_LINES + "줄까지",
                List.of(Param.no("path", "앞의 도구가 준 path 그대로", true, "[A-Za-z0-9_./-]{5,200}"), Param.number("line", "가운데에 둘 줄 번호", true, 1, 100_000)), MENU, Scope.NONE, true, Set.of("line", "text"), CODE_LINES, c -> {
            String path = c.code("path");
            Seen s = seen(c, null);
            if (!s.paths.contains(path) || !shown(path) || hidden(null, path)) throw new AiTool.BadArgument("이번 질문에서 받은 자리가 아님");
            Path f = code.resolve(path).normalize();
            if (!f.startsWith(code) || Files.isSymbolicLink(f) || !Files.isRegularFile(f)) throw new AiTool.BadArgument("없는 파일");
            List<String> all;
            try {
                all = Files.readAllLines(f, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("소스를 읽지 못함");
            }
            int at = c.number("line", 1), want = s.take(AROUND), from = Math.max(1, at - want / 2);
            if (want == 0) throw new AiTool.BadArgument("한 질문에 볼 수 있는 줄을 다 씀");
            List<Map<String, Object>> rows = IntStream.range(from, Math.min(all.size() + 1, from + want)).filter(i -> !SECRET.matcher(all.get(i - 1)).find()).mapToObj(i -> row("line", i, "text", cut(all.get(i - 1), 400))).toList();
            return new Rows(rows, rows.size(), Map.of(), row("path", path, "note", "커밋된 소스의 일부다. 앞뒤에 다른 코드가 있다"));
        });
    }

    private Loaded loaded() {
        Loaded l = files.load();
        if (l.latest() == null) throw new IllegalStateException("규칙 검사의 결과가 없음");
        return l;
    }

    private static long sum(List<Finding> in, Result r) { return in.stream().filter(f -> f.result() == r).mapToLong(Finding::count).sum(); }

    /** 이 실행에서 모델에 준 자리와 남은 소스 줄 수. 도구는 함께 돌 수 있다 */
    private static final class Seen {
        private final Set<String> paths = ConcurrentHashMap.newKeySet();
        private int left = CODE_LINES;

        synchronized int take(int want) {
            int n = Math.min(want, left);
            left -= n;
            return n;
        }
    }

    private static Seen seen(AiTool.Call c, String path) {
        // 실행마다 새로 만든 자리에만 적는다. 함께 쓰는 빈 자리(NONE)에 적으면 다른 사람의 실행과 섞인다
        if (c.talk() == null || c.talk() == AiTool.Talk.NONE) return new Seen();
        Seen s = (Seen) c.talk().run().updateAndGet(o -> o instanceof Seen ? o : new Seen());
        if (path != null) s.paths.add(path);
        return s;
    }

    static boolean shown(String path) { return !path.contains("..") && CODE.stream().anyMatch(path::startsWith) && CLOSED.stream().noneMatch(path::startsWith) && !path.contains("/orig/"); }

    /** 표의 이름이나 파일의 앞부분이 목록에 있으면 뺀다. 몇 개를 뺐는지는 어디에도 알리지 않는다 */
    private boolean hidden(String table, String path) { return hidden != null && hidden.stream().anyMatch(h -> h.equals(table) || path != null && h.contains("/") && path.startsWith(h)); }

    /** 덧붙인 말이나 견준 값에 뺀 표의 이름이 나오는가 */
    private boolean named(Finding f) {
        String all = f.item() + ' ' + f.note() + ' ' + f.evidence().stream().map(e -> String.valueOf(e.get("value"))).collect(Collectors.joining(" "));
        return hidden.stream().anyMatch(all::contains);
    }

    private static Set<String> hidden(Path file) {
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).stream().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            return null;
        }
    }

    private static String cut(Object v, int max) {
        String s = Objects.toString(v, null);
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
