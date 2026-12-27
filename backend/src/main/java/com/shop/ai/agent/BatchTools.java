package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.code.CodeCache;
import com.shop.common.web.BusinessException;
import com.shop.inventory.domain.StockExceptionView;
import com.shop.inventory.service.InventoryReconService;
import com.shop.inventory.service.StockExceptionService;
import com.shop.ops.IntegrityService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.shop.ai.agent.OperationsTools.MAX_ROWS;
import static com.shop.ai.agent.OperationsTools.limit;
import static com.shop.ai.tool.AiTool.row;

/** 매일 검증 해설(#19)의 도구 (구현 명세 3-1). 위반한 행의 번호는 주지 않고 규칙 이름과 건수만 준다 */
public class BatchTools {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final String NO_MEANING = "설명이 준비되지 않았습니다";
    /** 끝까지 돌지 못한 상태를 한 번에 묻는 값. 하나씩 물으면 중단이나 일부 실패를 빠뜨리고 "실패 없음"이라고 하게 된다 */
    private static final String PROBLEM = "PROBLEM";
    static final Set<String> PROBLEM_STATUS = Set.of("PARTIALLY_FAILED", "FAILED", "ABORTED");
    private static final Set<String> RUN_STATUS = Set.of("RUNNING", "SUCCEEDED", "PARTIALLY_FAILED", "FAILED", "ABORTED", "SKIPPED", PROBLEM);
    private static final Set<String> EXCEPTION_STATUS = Set.of("CHECKING", "ADJUSTED", "NO_ADJUSTMENT", "RESOLVED");
    static final Map<String, Set<String>> RULES = rules();
    /** 규칙을 검사하는 작업. "재고 예외"는 작업이 아니라 예외 유형의 설명이다 */
    static final Set<String> CHECK_JOBS = RULES.keySet().stream().filter(j -> !j.equals("재고 예외")).collect(Collectors.toUnmodifiableSet());
    /** 재고 대사의 종류. 대사 서비스의 목록과 같은지 시험한다 */
    static final Set<String> RECON_TYPES = RULES.get("재고 예외").stream().filter(t -> t.startsWith("INTERNAL_RECONCILIATION_")).collect(Collectors.toSet());
    /** 1차에 생기는 유형 */
    private static final Set<String> EXCEPTION_TYPE = Set.of("INTERNAL_RECONCILIATION_COMMITMENT", "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_TRANSFER", "INTERNAL_RECONCILIATION_FREEBIE",
            "FIELD_DISCOVERY", "OVERDUE_INBOUND_PLAN");

    /** 규칙이나 유형의 뜻과 확인할 화면. 문구는 세션이 채운다. 없으면 이름만 보인다 */
    /** todo는 사람이 미리 적어 둔 할 일이다. 모델이 할 일을 지어내지 않게 그대로 준다  */
    public record Guide(String meaning, String screen, String todo) {}

    private final BatchAdminService batches;
    private final StockExceptionService exceptions;
    private final Map<String, Guide> guides;
    private final CodeCache codes;
    private final Clock clock;
    private final IntegrityService integrity;

    /** 자료 검증 도구(data_checks) 없이 만든다 */
    public BatchTools(BatchAdminService batches, StockExceptionService exceptions, Map<String, Guide> guides, CodeCache codes, Clock clock) {
        this(batches, exceptions, guides, codes, clock, null);
    }

    public BatchTools(BatchAdminService batches, StockExceptionService exceptions, Map<String, Guide> guides, CodeCache codes, Clock clock, IntegrityService integrity) {
        this.integrity = integrity;
        this.batches = batches;
        this.exceptions = exceptions;
        this.guides = guides;
        this.codes = codes;
        this.clock = clock;
    }

    private static final Param DAYS = Param.number("days", "오늘까지 며칠. 지난주처럼 말로 부르는 기간은 period로", false, 1, 31);
    private static final Param PERIOD = Param.code("period", "말로 부르는 기간. 어제 YESTERDAY, 지난주 LAST_WEEK(월~일), 이번 주 THIS_WEEK, 지난달 LAST_MONTH, 이번 달 THIS_MONTH. 이번 주와 이번 달은 오늘까지. days와 함께 쓰지 않는다", false,
            Set.of("YESTERDAY", "LAST_WEEK", "THIS_WEEK", "LAST_MONTH", "THIS_MONTH"));

    /** 조회할 기간. "지난주"를 모델이 최근 7일로 바꾸지 않게 날짜는 서버가 정한다. 매출과 달리 오늘 돈 것도 봐야 해서 이번 주와 이번 달은 오늘까지다 */
    private static ToolKit.Period span(AiTool.Call c, LocalDate today) {
        String name = c.code("period");
        if (name == null) return new ToolKit.Period(today.minusDays(c.number("days", 7) - 1), today);
        if (c.args().get("days") != null) throw new ToolKit.BadArgument("기간");
        if (name.equals("YESTERDAY")) return new ToolKit.Period(today.minusDays(1), today.minusDays(1));
        ToolKit.Period p = StatTools.named(name, today);
        return name.startsWith("THIS_") ? new ToolKit.Period(p.from(), today) : p;
    }

    public List<AiTool> all() { return integrity == null ? List.of(run(), runs(), stockExceptions(), reconRuns()) : List.of(run(), runs(), stockExceptions(), reconRuns(), dataChecks()); }

    /** 작업 이름은 부를 때마다 읽는다. 목록은 작업 행이라 앱이 뜬 뒤 바뀌지 않지만 만들 때 DB를 읽지 않으려는 것이다 */
    private Map<String, String> jobNames() {
        return names(batches.jobs());
    }

    private static Map<String, String> names(List<JobView> jobs) {
        Map<String, String> m = new LinkedHashMap<>();
        jobs.forEach(j -> m.put(j.jobCd, j.jobNm));
        return m;
    }

    private Map<String, Object> view(RunView r, String jobNm) {
        return row("runId", r.batchRunId, "jobCd", r.jobCd, "jobNm", jobNm, "status", ToolKit.name(codes, "BATCH_RUN_STATUS", r.batchRunStatusCd), "startedAt", ToolKit.at(r.startedAt), "endedAt", ToolKit.at(r.endedAt),
                "targetCnt", r.targetCnt, "failedCnt", r.failureCnt, "errorSummary", safe(r.errorSummaryCn));
    }

    /** 배치가 스스로 적는 문장의 낱말. 여기에 없는 한글은 오류 글에 섞인 이름이나 상품명일 수 있어 보내지 않는다 */
    private static final Set<String> ERROR_WORDS = java.util.Arrays.stream(("실패 진행 없음 한도 초과 작업 사용 중지 같은 기준 일자 실행이 이미 있음 재실행된 실행 앱을 끄는 중이라 남은 규칙을 돌리지 않음 제한 시간이 지나 잠금이 다른 실행으로 넘어가 "
            + "대상을 처리하지 시간 한도로 멈춤 잠금 대기로 건너뜀 대기 검증 쿼리 앞 끝나지 감시 작업이 정리 테이블 잠겨 있어 오류로 출고 묶음 백업 중").split(" ")).collect(Collectors.toUnmodifiableSet());
    private static final Pattern PIECE = Pattern.compile("[^\\s,:;()]+");
    static final String HIDDEN_ERROR = "오류 내용은 배치 화면에서 확인";

    /**
     * 모델에 주는 오류 요약. 가릴 모양을 찾지 않고 보내도 되는 것만 남긴다: 대문자 코드, 예외 이름, 건수, DB 오류 번호, 배치가 스스로 적는 낱말.
     * 결제번호, 주문·웹훅의 내부 번호, 이름, 이메일은 모양이 달라도 남지 않는다. 화면과 DB의 값은 그대로다
     */
    static String safe(String s) {
        if (s == null) return null;
        if (s.matches("(?s)[0-9]{4,5}: .*")) return "DB 오류 번호 " + s.substring(0, s.indexOf(':'));
        String t = s.replaceAll("(?<=[0-9]),(?=[0-9]{3})", "");   // "1,234건"이 "234건"이 되지 않게
        boolean listed = t.startsWith("실패 ");   // "실패 2건: 대상:번호 오류코드, …"는 배치가 적은 목록이라 낱말 하나짜리 코드도 이름이 아니다
        // 모르는 한글이 섞인 문장은 낱말이나 건수를 골라 남기면 뜻이 달라진다("처리하지 못함"의 못함이 빠짐). 그때는 코드만 남긴다
        boolean unknown = PIECE.matcher(t).results().anyMatch(r -> r.group().matches(".*[가-힣].*") && !sendable(r.group(), listed));
        String m = PIECE.matcher(t).replaceAll(r -> sendable(r.group(), listed) && !(unknown && !listed && r.group().matches(".*[가-힣].*")) && !(unknown && ERROR_WORDS.contains(r.group()) && !r.group().equals("실패")) && !value(t, r.start(), r.end()) ? r.group() : "");
        m = m.replaceAll("\\(\\s*\\)", "").replaceAll("\\s+(?=[,:;)])|(?<=\\()\\s+", "").replaceAll(":{2,}", ":").replaceAll("(?<=[A-Za-z_]):(?=[\\s,;)]|$)", "").replaceAll("(?:[,;]\\s*){2,}", ", ").replaceAll(":\\s*,\\s*", ": ").replaceAll("\\s+", " ").replaceAll("^[\\s,:;]+|[\\s,:;]+$", "");
        if (!Pattern.compile("[A-Za-z]|[가-힣]{2}").matcher(m).find()) return s.isBlank() ? null : HIDDEN_ERROR;
        return m.length() <= 300 ? m : m.substring(0, 300);
    }

    /** 쌍점 바로 뒤의 값("FILE:hong_gildong")은 번호나 이름일 수 있다. 규칙과 대사의 이름, 다음 갈래("ITEM:5:MEMBER:31"의 MEMBER)만 남긴다 */
    private static boolean value(String s, int from, int to) {
        return from > 0 && s.charAt(from - 1) == ':' && !(to < s.length() && s.charAt(to) == ':') && !s.substring(0, from).matches("(?s).*(?<![A-Z_])(?:RULE|RECON|SIGNAL|GRADE):");
    }

    private static boolean sendable(String w, boolean listed) {
        return w.matches("[0-9]{1,7}건") || w.matches("[A-Z][A-Za-z]{2,60}(?:Exception|Error)") || w.matches("[A-Z]+(?:_[A-Z]+)+") || listed && w.matches("[A-Z]{3,30}|[a-z]+(?:_[a-z]+)+") || ERROR_WORDS.contains(w);
    }

    private Map<String, Object> found(String cd, long cnt) {
        Guide g = guides.get(cd);
        return row("ruleCd", cd, "count", cnt, "meaning", g == null ? NO_MEANING : g.meaning(), "screen", g == null ? null : g.screen(), "todo", g == null ? null : g.todo());
    }

    /** 작업마다 돌아야 하는 규칙. 결과에 없으면 돌지 않은 것이다 */
    private static Map<String, Set<String>> rules() {
        try (InputStream in = BatchTools.class.getResourceAsStream("/ai/rule_guide.tsv")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).filter(l -> !l.isBlank()).map(l -> l.split("\t", -1))
                    .collect(Collectors.groupingBy(c -> c[0], Collectors.mapping(c -> c[1], Collectors.toSet())));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * 실행 하나의 검사 결과. 실행 상태가 "성공"이어도 위반이 있을 수 있다
     *
     * @param found 위반이 있는 규칙, 차이가 있는 재고 대사, 새 감시 신호와 건수
     * @param notVerified 돌아야 하는데 끝까지 확인하지 못한 규칙의 수
     */
    private record Checked(boolean checkJob, Map<String, Long> found, int expected, int verified, long notVerified, boolean hasRecons, int compared, long differences, long news, int reconFailed, int reconSkipped, long reconNotRun) {
        long unverified() { return notVerified + reconFailed + reconNotRun; }

        /** 셋의 구분은 서버가 정한다. 위반이 없어도 확인하지 못한 것이 있으면 정상이 아니다 */
        String verdict() {
            if (!checkJob) return null;
            return found.isEmpty() ? unverified() > 0 ? "위반은 찾지 못했으나 미검증 있음" : "정상" : unverified() > 0 ? "위반 확인, 미검증도 있음" : "위반 확인";
        }
    }

    private static Checked checked(RunView r) {
        JsonNode result = r.resultSummaryJson == null ? JSON.createObjectNode() : JSON.readTree(r.resultSummaryJson);
        Map<String, Long> found = new LinkedHashMap<>();
        Map<String, Boolean> rules = new LinkedHashMap<>();   // 끝까지 확인했는가. 판정은 무결성 관제와 같다
        for (JsonNode n : result.path("checks")) {
            rules.merge(n.path("rule").asString(), IntegrityService.verified(n), Boolean::logicalAnd);
            if (n.path("violations").asLong(0) > 0) found.merge(n.path("rule").asString(), n.path("violations").asLong(), Long::sum);
        }
        // 재고 대사의 차이와 감시 신호는 checks에 없다. 빼면 차이를 찾은 실행을 위반 없음으로 설명하게 된다
        long differences = 0, news = 0;
        int compared = 0, failed = 0, skipped = 0;
        Set<String> reconTypes = new HashSet<>();
        for (JsonNode n : result.path("recons")) {
            reconTypes.add(n.path("type").asString());
            if (n.has("failed")) failed++;
            else if (n.has("skipped")) skipped++;
            else {
                compared++;
                differences += n.path("differences").asLong();
                news += n.path("new").asLong();
                if (n.path("differences").asLong() > 0) found.merge(n.path("type").asString(), n.path("differences").asLong(), Long::sum);
            }
        }
        for (JsonNode n : result.path("signals")) if (n.path("new").asLong() > 0) found.merge(n.path("type").asString(), n.path("new").asLong(), Long::sum);
        Set<String> expected = CHECK_JOBS.contains(r.jobCd) ? RULES.get(r.jobCd) : rules.keySet();   // 검사 목록에 없는 작업이 남긴 미검증도 센다
        long reconNotRun = InventoryReconService.JOB.equals(r.jobCd) ? RECON_TYPES.stream().filter(x -> !reconTypes.contains(x)).count() : 0;
        return new Checked(!rules.isEmpty() || !expected.isEmpty() || !result.path("recons").isEmpty(), found, expected.size(), (int) rules.values().stream().filter(v -> v).count(),
                expected.stream().filter(x -> !rules.getOrDefault(x, false)).count(), result.has("recons"), compared, differences, news, failed, skipped, reconNotRun);
    }

    private AiTool run() {
        return new AiTool("batch_run", "배치 실행 하나. summary가 실행 결과이고, rows는 매일 검증에서 위반이 나온 규칙이나 재고 대사가 찾은 차이와 건수, 규칙의 뜻(meaning), 확인할 화면(screen), 사람이 적어 둔 할 일(todo). verdict가 위반 확인, 미검증, 정상의 구분이다", List.of(Param.number("runId", "실행 번호", true, 1, Integer.MAX_VALUE)),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary", "checkedRuleCnt", "verdict", "ruleCd", "count", "meaning", "screen", "todo"), 100, c -> {
            RunView r;
            try {
                r = batches.run(c.number("runId", 0));
            } catch (BusinessException e) {   // 없는 번호
                return new Rows(List.of(), 0, Map.of(), row("runId", c.number("runId", 0), "note", "그 번호의 실행 기록이 없다."));
            }
            Map<String, Object> m = view(r, jobNames().get(r.jobCd));
            Checked k = checked(r);
            List<String> notes = new ArrayList<>();
            if ("RUNNING".equals(r.batchRunStatusCd)) notes.add("아직 도는 중이라 끝난 결과가 아니다.");
            if (!k.checkJob()) notes.add("규칙을 검사하는 작업이 아니거나 검사 결과가 남지 않았다.");
            else notes.add("rows에는 위반이 있는 규칙" + (k.hasRecons() ? "과 재고 대사의 차이, 새 감시 신호" : "") + "만 있다.");
            if (k.notVerified() > 0) notes.add("규칙 " + k.expected() + "개 가운데 " + k.notVerified() + "개는 이 실행에서 확인하지 못했다. 통과한 것이 아니다.");
            if (k.compared() > 0) notes.add("재고 대사 " + k.compared() + "종을 비교해 차이 " + k.differences() + "건, 그 가운데 새로 찾은 것 " + k.news() + "건.");
            if (k.reconFailed() > 0) notes.add("재고 대사 " + k.reconFailed() + "종은 실패해 비교하지 못했다.");
            if (k.reconNotRun() > 0) notes.add("재고 대사 " + k.reconNotRun() + "종은 이 실행에서 돌지 않았다. 차이가 없는 것이 아니다.");
            if (k.reconSkipped() > 0) notes.add("재고 대사 " + k.reconSkipped() + "종은 같은 기준일에 이미 돌아 이 실행에서는 건너뛰었다.");
            m.put("checkedRuleCnt", k.verified());
            m.put("verdict", List.of("RUNNING", "SKIPPED").contains(r.batchRunStatusCd) ? null : k.verdict());
            List<Map<String, Object>> rules = k.found().entrySet().stream().map(e -> found(e.getKey(), e.getValue())).toList();
            return new Rows(rules, rules.size(), m, row("runId", r.batchRunId, "note", String.join(" ", notes)));
        });
    }

    private static final String HISTORY_NOTE = "status의 성공은 작업이 끝까지 돌았다는 뜻이고 검사를 통과했다는 뜻이 아니다. violatedCnt는 위반이 나온 규칙, 차이가 있는 재고 대사, 새 감시 신호의 수, unverifiedCnt는 확인하지 못한 수다. 둘이 비어 있으면 검사하는 작업이 아니거나, 건너뛰었거나, 아직 도는 중이다.";

    /** 이력의 한 줄. 검사하는 작업이면 위반과 확인하지 못한 수를 붙인다. 건너뛴 실행은 검사하지 않았고 도는 실행은 아직 끝나지 않았으므로 비운다 */
    private Map<String, Object> history(RunView r, String jobNm) {
        Map<String, Object> m = view(r, jobNm);
        if (!CHECK_JOBS.contains(r.jobCd) || "SKIPPED".equals(r.batchRunStatusCd) || "RUNNING".equals(r.batchRunStatusCd)) return m;
        Checked k = checked(r);
        m.put("violatedCnt", k.found().size());
        m.put("unverifiedCnt", k.unverified());
        m.put("verdict", k.verdict());
        return m;
    }

    /** 건너뛴 실행은 검사한 것이 아니라서 뺀다 */
    private static final Set<String> STARTED_STATUS = Set.of("RUNNING", "SUCCEEDED", "PARTIALLY_FAILED", "FAILED", "ABORTED");

    /**
     * 오늘 아직 돌지 않은 검사 작업. 돌지 않은 작업은 이력에 줄이 없어, 이력만 보면 "돈 것은 모두 통과"를 "모두 통과"로 말하게 된다.
     * 늦었는지는 배치 감시와 같은 기준으로 본다. 작업 하나만 물었으면 그 작업만 본다
     */
    private String notStartedToday(String jobCd, LocalDate today, List<JobView> jobs) {
        List<String> asked = CHECK_JOBS.stream().filter(cd -> jobCd == null || cd.equals(jobCd)).sorted().toList();
        if (asked.isEmpty()) return "";
        Map<String, JobView> byCd = jobs.stream().collect(Collectors.toMap(j -> j.jobCd, j -> j));
        Set<String> started = batches.runsWithResult(jobCd, STARTED_STATUS, today, today, 1, 100, CHECK_JOBS, true).items().stream().map(r -> r.jobCd).collect(Collectors.toSet());
        Set<String> line = batches.checkLine();   // 회원 탈퇴 확정은 이 줄에서 돌지 않아 기다리지도, 기다리게 하지도 않는다
        boolean running = jobs.stream().anyMatch(j -> line.contains(j.jobCd) && j.lastRun != null && "RUNNING".equals(j.lastRun.batchRunStatusCd));
        List<String> none = asked.stream().filter(cd -> !started.contains(cd)).map(cd -> byCd.get(cd) instanceof JobView j ? j.jobNm + "(" + why(j, running && line.contains(j.jobCd)) + ", 정해진 때 " + j.scheduleDesc
                + ", 마지막 시작 " + (j.lastRun == null ? "없음" : ToolKit.at(j.lastRun.startedAt)) + ")" : cd + "(등록된 작업이 없음)").toList();
        if (none.isEmpty()) return "";
        return " 오늘 아직 돌지 않은 검사 작업: " + String.join("; ", none) + ". 통과한 것이 아니다. 지금은 " + ToolKit.at(LocalDateTime.now(clock)) + "이다.";
    }

    private static final java.util.regex.Pattern DAILY = java.util.regex.Pattern.compile("매일 ([01]\\d|2[0-3]):([0-5]\\d)");

    /** 오늘 정해진 때가 지났는가. 주기는 표시용 글이라 "매일 시:분" 모양이 아니면 모른다(null) */
    private static Boolean passed(String scheduleDesc, LocalDateTime now) {
        java.util.regex.Matcher m = DAILY.matcher(scheduleDesc == null ? "" : scheduleDesc);
        return m.matches() ? !now.isBefore(now.toLocalDate().atTime(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)))) : null;
    }

    /** 어제 낮에 손으로 다시 돌렸으면 새벽 실행이 빠져도 감시 기준으로는 늦지 않다. 그래서 정해진 때가 지났는지를 따로 말한다 */
    private String why(JobView j, boolean waiting) {
        LocalDateTime now = LocalDateTime.now(clock);
        Boolean passed = passed(j.scheduleDesc, now);
        if (!"Y".equals(j.useYn)) return "사용 중지";
        if (j.lastRun == null) return "실행 기록이 없음";
        if ("SKIPPED".equals(j.lastRun.batchRunStatusCd) && j.lastRun.startedAt.toLocalDate().equals(now.toLocalDate())) return "오늘은 건너뛰기만 함";
        boolean overdue = batches.overdue(j);
        if (waiting && (overdue || Boolean.TRUE.equals(passed))) return "다른 검사가 도는 중이라 차례를 기다리는 것일 수 있음";
        if (overdue) return "늦음";
        return passed == null ? "감시 기준으로는 아직 늦지 않음" : passed ? "오늘 정해진 때가 지났는데 돌지 않음. 감시 기준으로는 아직 늦지 않음" : "오늘 정해진 때 전";
    }

    private AiTool runs() {
        return new AiTool("batch_runs", "배치 실행 이력. 최근 것부터. 기본 7일. status의 성공은 끝까지 돌았다는 뜻이고 검사 통과가 아니다. 매일 검증과 재고 대사의 결과는 violatedCnt와 unverifiedCnt로 본다", List.of(Param.no("jobCd", "작업 코드", false, "[A-Z_]{3,50}"), Param.code("status", "실행 상태: RUNNING 실행 중, SUCCEEDED 성공, PARTIALLY_FAILED 일부 실패, FAILED 실패, ABORTED 중단, SKIPPED 건너뜀, PROBLEM 일부 실패·실패·중단을 한꺼번에", false, RUN_STATUS),
                ToolKit.yes("checksOnly", "매일 검증과 재고 대사의 실행만 보려면 Y. 분마다 도는 작업에 밀리지 않는다"),
                DAYS, PERIOD, limit()),
                "SYS_BATCH", Scope.NONE, true, Set.of("runId", "jobCd", "jobNm", "status", "startedAt", "endedAt", "targetCnt", "failedCnt", "errorSummary", "violatedCnt", "unverifiedCnt", "verdict"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            ToolKit.Period span = span(c, today);
            String status = c.code("status");
            var p = batches.runsWithResult(c.code("jobCd"), status == null ? null : status.equals(PROBLEM) ? PROBLEM_STATUS : Set.of(status), span.from(), span.to(), 1, c.number("limit", MAX_ROWS), CHECK_JOBS, "Y".equals(c.code("checksOnly")));
            List<JobView> jobs = batches.jobs();
            Map<String, String> names = names(jobs);
            return new Rows(p.items().stream().map(r -> history(r, names.get(r.jobCd))).toList(), p.totalCnt(), Map.of(),
                    row("from", span.from(), "to", span.to(), "jobCd", c.code("jobCd") == null ? "전체" : c.code("jobCd"),
                            "status", status == null ? "전체" : status.equals(PROBLEM) ? "일부 실패, 실패, 중단" : ToolKit.name(codes, "BATCH_RUN_STATUS", status),
                            "checksOnly", c.code("checksOnly") == null ? "전체" : "매일 검증과 재고 대사만", "note", HISTORY_NOTE + (span.to().isBefore(today) ? "" : notStartedToday(c.code("jobCd"), today, jobs))));
        });
    }

    private AiTool stockExceptions() {
        return new AiTool("stock_exceptions", "담당 창고의 재고 예외. bookQty는 장부, comparedQty는 비교한 수량", List.of(Param.code("status", "처리 상태: CHECKING 확인 중, ADJUSTED 조정 완료, NO_ADJUSTMENT 조정 없음, RESOLVED 처리 완료", false, EXCEPTION_STATUS),
                Param.code("type", "예외 유형: INTERNAL_RECONCILIATION_COMMITMENT 내부 대사 확보, INTERNAL_RECONCILIATION_INBOUND_PLAN 내부 대사 입고 예정, INTERNAL_RECONCILIATION_TRANSFER 내부 대사 창고 이동, INTERNAL_RECONCILIATION_FREEBIE 내부 대사 사은품, FIELD_DISCOVERY 현장 발견, OVERDUE_INBOUND_PLAN 예정일 지난 미입고", false, EXCEPTION_TYPE), limit()),
                "INV_STOCK", Scope.WAREHOUSE, true, Set.of("exceptionId", "type", "meaning", "warehouse", "sku", "styleNm", "bookQty", "comparedQty", "differenceQty", "status", "detectedAt"), MAX_ROWS, c -> {
            List<StockExceptionView> l = exceptions.list(c.code("type"), c.code("status"), c.warehouses().forService(), null, null);
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(e -> {
                Guide g = guides.get(e.stockExceptionTypeCd);
                return row("exceptionId", e.stockExceptionId, "type", ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", e.stockExceptionTypeCd), "meaning", g == null ? NO_MEANING : g.meaning(), "warehouse", e.warehouseNm,
                        "sku", e.skuNo, "styleNm", e.styleNm, "bookQty", e.lastBookQty, "comparedQty", e.lastComparedQty, "differenceQty", e.lastDifferenceQty,
                        "status", ToolKit.name(codes, "STOCK_EXCEPTION_STATUS", e.stockExceptionStatusCd), "detectedAt", ToolKit.at(e.detectedAt));
            }).toList(), l.size(), Map.of(), row("status", c.code("status") == null ? "전체" : ToolKit.name(codes, "STOCK_EXCEPTION_STATUS", c.code("status")),
                    "type", c.code("type") == null ? "전체" : ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", c.code("type"))));
        });
    }

    private AiTool reconRuns() {
        return new AiTool("recon_runs", "재고 대사 실행 결과. 최근 것부터. 기본 7일", List.of(DAYS, PERIOD, limit()),
                "INV_STOCK", Scope.NONE, true, Set.of("runId", "type", "target", "baseDt", "startedAt", "status", "comparedCnt", "differenceCnt", "newExceptionCnt"), MAX_ROWS, c -> {
            LocalDate today = LocalDate.now(clock);
            ToolKit.Period span = span(c, today);
            var l = exceptions.runs(null, span.from(), span.to());
            return new Rows(l.stream().limit(c.number("limit", MAX_ROWS)).map(r -> row("runId", r.reconciliationRunId, "type", ToolKit.name(codes, "STOCK_EXCEPTION_TYPE", r.reconciliationTypeCd), "target", ToolKit.name(codes, "STOCK_RECONCILIATION_TARGET", r.reconciliationTargetCd),
                    "baseDt", r.reconciliationDt, "startedAt", ToolKit.at(r.startedAt), "status", ToolKit.name(codes, "STOCK_RECONCILIATION_RUN_STATUS", r.reconciliationRunStatusCd), "comparedCnt", r.actualComparisonCnt, "differenceCnt", r.differenceCnt,
                    "newExceptionCnt", r.newExceptionCnt)).toList(), l.size(), Map.of(), row("from", span.from(), "to", span.to(), "note", "언제 돌았는지는 startedAt이고, baseDt는 견준 재고의 날짜다. from과 to는 baseDt로 거른 기간이다. 찾은 차이가 지금도 남아 있는지는 재고 예외의 처리 상태로 본다."));
        });
    }

    /** 무결성 관제의 영역과 화면에 쓰는 이름 */
    private static final Map<String, String> AREAS = new LinkedHashMap<>();
    static {
        AREAS.put("ORDER", "주문");
        AREAS.put("PAYMENT", "결제와 환불");
        AREAS.put("STOCK", "재고");
        AREAS.put("DELIVERY", "배송");
        AREAS.put("PRODUCT", "상품");
        AREAS.put("MEMBER", "회원");
        AREAS.put("SYSTEM", "시스템");
        AREAS.put("AI", "AI");
    }
    private static final int DETAIL_MAX = 5;

    /**
     * "주문, 결제, 재고 자료에 문제가 있나"에 답하는 도구. 무결성 관제와 같은 마지막 결과를 영역마다 한 줄로 준다. 검증을 돌리지 않는다.
     * 오래된 결과에 위반이 없었다는 것은 지금 문제가 없다는 뜻이 아니다. 그래서 결과의 때와 판정을 서버가 함께 정해 준다. 위반한 행의 번호는 주지 않는다
     */
    private AiTool dataChecks() {
        return new AiTool("data_checks", "주문, 결제, 재고 같은 자료의 정합성 검증 결과. 영역마다 한 줄이고 언제 돌았든 마지막 결과를 준다. verdict가 판정, resultAt이 그 결과가 나온 때다. 검증을 새로 돌리지 않는다",
                List.of(Param.code("area", "한 영역만 볼 때: ORDER 주문, PAYMENT 결제와 환불, STOCK 재고, DELIVERY 배송, PRODUCT 상품, MEMBER 회원, SYSTEM 시스템, AI", false, AREAS.keySet())),
                "SYS_BATCH", Scope.NONE, true, Set.of("area", "verdict", "resultAt", "oldestResultAt", "ageDays", "ruleCnt", "noResultAreas", "passedCnt", "pastPassedCnt", "violatedCnt", "unverifiedCnt", "notBuiltCnt", "knownExceptionCnt", "openExceptionCnt", "detail"), AREAS.size(), c -> {
            var read = integrity.view();
            if (read.value() == null || read.stale()) throw new IllegalStateException("검증 결과를 읽지 못함");   // 0줄로 주면 "없다"가 된다
            LocalDateTime now = LocalDateTime.now(clock);
            String asked = c.code("area");
            @SuppressWarnings("unchecked") List<Map<String, Object>> domains = (List<Map<String, Object>>) read.value().get("domains");
            @SuppressWarnings("unchecked") List<Map<String, Object>> exceptions = (List<Map<String, Object>>) read.value().getOrDefault("stockExceptions", List.of());
            List<Map<String, Object>> rows = domains.stream().filter(d -> asked == null || asked.equals(d.get("domain"))).map(d -> area(d, exceptions, now)).toList();
            boolean normal = !rows.isEmpty() && rows.stream().allMatch(r -> "정상".equals(r.get("verdict")));
            return new Rows(rows, rows.size(), total(rows, normal), row("area", asked == null ? "전체" : AREAS.get(asked), "note",
                    "지금은 " + ToolKit.at(now) + "이다. summary의 수는 모든 영역을 더한 것이고, 영역의 수는 그 영역의 것이다. ruleCnt는 규칙의 수(아직 만들지 않은 검사도 셈)다. noResultAreas는 결과가 한 번도 나오지 않은 영역이라 resultAt을 말할 때 함께 빼고 말한다. 정상은 정해 둔 규칙을 모두 통과했다는 뜻이다. violatedCnt는 위반이 나온 규칙, unverifiedCnt는 지금 상태를 모르는 규칙의 수다. pastPassedCnt는 unverifiedCnt 가운데 오래된 결과에서만 통과한 규칙이라 지금도 맞는지는 모른다. unverifiedCnt에 이미 들어 있으니 나머지라고 하거나 따로 더하지 않는다. "
                            + "notBuiltCnt는 아직 만들지 않은 검사, knownExceptionCnt는 확인해 둔 예외만 남은 규칙이다. 오래된 결과는 resultAt의 날짜와 함께 그때의 결과로만 말한다."));
        });
    }

    /** 물은 영역을 모두 더한 수. 모델이 한 영역의 수를 전체의 수로 말하지 않게 서버가 준다 */
    private static Map<String, Object> total(List<Map<String, Object>> rows, boolean normal) {
        Map<String, Object> m = row("verdict", normal ? "정상" : "정상이라고 할 수 없음");
        for (String k : List.of("ruleCnt", "passedCnt", "pastPassedCnt", "violatedCnt", "unverifiedCnt", "notBuiltCnt", "knownExceptionCnt")) m.put(k, rows.stream().mapToLong(r -> r.get(k) instanceof Number n ? n.longValue() : 0).sum());
        List<String> none = rows.stream().filter(r -> r.get("resultAt") == null).map(r -> (String) r.get("area")).toList();
        m.put("noResultAreas", none.isEmpty() ? null : String.join(", ", none));
        return m;
    }

    /** 확인 중인 예외를 찾은 때. 가장 이른 것과 늦은 것 */
    private static String found(List<Map<String, Object>> exceptions) {
        List<String> at = exceptions.stream().filter(e -> "CHECKING".equals(e.get("statusCd"))).flatMap(e -> java.util.stream.Stream.of("firstDetectedAt", "lastDetectedAt").map(k -> ToolKit.at(e.get(k)))).filter(java.util.Objects::nonNull)
                .map(s -> s.replace(' ', 'T')).sorted().toList();
        return at.isEmpty() ? ", 찾은 때 모름" : at.getFirst().equals(at.getLast()) ? ", " + at.getFirst() + "에 찾음" : ", 처음 찾은 때 " + at.getFirst() + ", 마지막으로 찾은 때 " + at.getLast();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> area(Map<String, Object> d, List<Map<String, Object>> exceptions, LocalDateTime now) {
        List<IntegrityService.Rule> rules = (List<IntegrityService.Rule>) d.get("rules");
        List<IntegrityService.Rule> bad = rules.stream().filter(r -> r.status() == IntegrityService.Status.DEFECT).toList();
        List<LocalDateTime> at = rules.stream().map(IntegrityService.Rule::checkedAt).filter(java.util.Objects::nonNull).sorted().toList();
        long open = d.get("openExceptionCnt") instanceof Number n ? n.longValue() : 0;
        long past = rules.stream().filter(r -> r.status() == IntegrityService.Status.UNVERIFIED && r.why() == IntegrityService.Why.OUTDATED && Long.valueOf(0).equals(r.violations())).count();
        String verdict = switch ((IntegrityService.Status) d.get("status")) {
            case NORMAL -> "정상";
            case KNOWN_EXCEPTION -> "확인해 둔 예외만 있음";
            case DEFECT -> bad.isEmpty() ? "확인 중인 재고 예외가 남아 있음" + (past > 0 ? ". 규칙은 오래된 결과라 지금은 모름" : "") : open == 0 && bad.stream().allMatch(r -> r.why() == IntegrityService.Why.OUTDATED || r.checkedAt() != null && r.checkedAt().toLocalDate().isBefore(now.toLocalDate().minusDays(1))) ? "위반 확인. 오래된 결과라 지금도 남아 있는지는 모름" : "위반 확인";
            case UNVERIFIED -> at.isEmpty() ? "검증한 기록이 없어 모름" : past > 0 ? "마지막 결과에 위반은 없었으나 오래되어 지금은 모름" : "위반은 찾지 못했으나 미검증 있음";
        };
        List<String> detail = new ArrayList<>(bad.stream().limit(DETAIL_MAX).map(r -> (r.meaning() == null ? r.ruleCd() : r.meaning()) + " (" + (r.extent() != null && r.extent().violationsAtLeast() ? "적어도 " : "") + r.violations() + "건)").toList());
        if (bad.size() > DETAIL_MAX) detail.add("그 밖에 규칙 " + (bad.size() - DETAIL_MAX) + "개");
        if (open > 0) detail.add("확인 중인 재고 예외 (" + open + "건" + found(exceptions) + ")");   // 언제 찾은 것인지 없으면 오늘 생긴 문제처럼 들린다
        return row("area", AREAS.get((String) d.get("domain")), "verdict", verdict, "resultAt", at.isEmpty() ? null : ToolKit.at(at.getLast()),
                "oldestResultAt", at.isEmpty() || at.getFirst().toLocalDate().equals(at.getLast().toLocalDate()) ? null : ToolKit.at(at.getFirst()),
                "ageDays", at.isEmpty() ? null : java.time.temporal.ChronoUnit.DAYS.between(at.getLast().toLocalDate(), now.toLocalDate()),
                "ruleCnt", rules.size(), "passedCnt", rules.stream().filter(r -> r.status() == IntegrityService.Status.NORMAL).count(), "pastPassedCnt", past, "violatedCnt", bad.size(), "unverifiedCnt", d.get("unverifiedCnt"), "notBuiltCnt", d.get("notBuiltCnt"), "knownExceptionCnt", rules.stream().filter(r -> r.status() == IntegrityService.Status.KNOWN_EXCEPTION).count(),
                "openExceptionCnt", d.get("openExceptionCnt"), "detail", detail.isEmpty() ? null : String.join("; ", detail));
    }
}
