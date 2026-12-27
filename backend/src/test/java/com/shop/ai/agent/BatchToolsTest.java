package com.shop.ai.agent;

import com.shop.batch.SumChecks;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunPage;
import com.shop.batch.admin.BatchViews.RunView;
import com.shop.common.code.CodeCache;
import com.shop.inventory.mapper.ReconMapper;
import com.shop.inventory.service.InventoryReconService;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.payment.service.PaymentDailyCheckService;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.system.service.CodeDailyCheckService;
import com.shop.system.service.SystemDailyCheckService;
import com.shop.inventory.service.StockExceptionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 매일 검증 해설의 batch_run: 결과를 빠뜨리거나 돌지 않은 것을 통과로 보이지 않는다. DB 없음 */
class BatchToolsTest {

    /** 사은품 대사까지 포함한 현재 재고 대사 결과의 모양 */
    private static final String RECONS = """
            "recons": [{"new": 1, "type": "INTERNAL_RECONCILIATION_COMMITMENT", "runId": 10, "compared": 4964, "differences": 1},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_INBOUND_PLAN", "runId": 11, "compared": 2, "differences": 0},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_TRANSFER", "runId": 12, "compared": 2, "differences": 0},
                       {"new": 0, "type": "INTERNAL_RECONCILIATION_FREEBIE", "runId": 13, "compared": 1, "differences": 0}]""";

    /** 합계 규칙까지 든 재고 대사의 규칙 */
    private static final List<String> INVENTORY = all(InventoryReconService.RULES, SumChecks.INVENTORY);

    private static List<String> all(List<String> rules, List<SumChecks.Rule> sums) {
        return java.util.stream.Stream.concat(rules.stream(), sums.stream().map(SumChecks.Rule::code)).toList();
    }

    private static String checks(List<String> rules) {
        return "\"checks\": [" + rules.stream().map(r -> "{\"rule\": \"" + r + "\", \"violations\": 0}").collect(Collectors.joining(", ")) + "]";
    }

    private static Rows run(String job, String status, String json) {
        BatchAdminService batches = mock(BatchAdminService.class);
        RunView r = new RunView();
        r.batchRunId = 15L;
        r.jobCd = job;
        r.batchRunStatusCd = status;
        r.resultSummaryJson = json;
        when(batches.run(15L)).thenReturn(r);
        return new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), mock(CodeCache.class), Clock.systemDefaultZone()).all().getFirst().query()
                .run(new Call(new AiSubject.Admin(1, 1), Map.of("runId", 15), null, null));
    }

    /** 실행 이력 도구. runs의 순서대로 돌려준다 */
    private static Rows history(Map<String, Object> args, RunView... runs) {
        BatchAdminService batches = mock(BatchAdminService.class);
        when(batches.runsWithResult(any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenAnswer(i -> {
            assertThat(i.<Collection<String>>getArgument(6)).isEqualTo(BatchTools.CHECK_JOBS);
            if (i.<Collection<String>>getArgument(1) instanceof Collection<?> asked && asked.contains("SUCCEEDED") && asked.size() > 1) {   // 오늘 돈 검사 작업을 묻는 조회
                assertThat(i.<Object>getArgument(2)).isEqualTo(i.<Object>getArgument(3)).isEqualTo(java.time.LocalDate.now());
                assertThat(asked.contains("SKIPPED")).isFalse();
                assertThat(i.<Boolean>getArgument(7)).isTrue();
                List<RunView> started = java.util.Arrays.stream(runs).filter(x -> asked.contains(x.batchRunStatusCd) && BatchTools.CHECK_JOBS.contains(x.jobCd)).toList();
                return new RunPage(1, 100, started.size(), started);
            }
            Object s = args.get("status");
            assertThat(i.<Object>getArgument(1)).isEqualTo(s == null ? null : s.equals("PROBLEM") ? Set.of("PARTIALLY_FAILED", "FAILED", "ABORTED") : Set.of(s));
            assertThat(i.<Boolean>getArgument(7)).isEqualTo(args.containsKey("checksOnly"));
            return new RunPage(1, 20, runs.length, List.of(runs));
        });
        CodeCache codes = mock(CodeCache.class);
        return new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), codes, Clock.systemDefaultZone()).all().get(1).query()
                .run(new Call(new AiSubject.Admin(1, 1), args, null, null));
    }

    private static RunView view(String job, String status, String json) {
        RunView r = new RunView();
        r.batchRunId = 15L;
        r.jobCd = job;
        r.batchRunStatusCd = status;
        r.resultSummaryJson = json;
        return r;
    }

    private static String note(Rows r) { return r.conditions().get("note").toString(); }

    @Test
    @DisplayName("재고 대사가 찾은 차이와 새 감시 신호가 규칙 위반과 함께 나온다. 차이가 없는 대사는 줄이 없다")
    void reconciliation() {
        Rows r = run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + ", \"signals\": [{\"new\": 2, \"type\": \"OVERDUE_INBOUND_PLAN\"}]}");
        assertThat(r.rows()).extracting(x -> x.get("ruleCd") + "=" + x.get("count")).containsExactly("INTERNAL_RECONCILIATION_COMMITMENT=1", "OVERDUE_INBOUND_PLAN=2");
        assertThat(r.rows()).allSatisfy(x -> assertThat(x).containsEntry("screen", "STOCK_EXCEPTIONS").doesNotContainEntry("meaning", BatchTools.NO_MEANING));
        assertThat(note(r)).contains("재고 대사 4종을 비교해 차이 1건, 그 가운데 새로 찾은 것 1건").doesNotContain("돌지 않았다");
        assertThat(r.summary()).containsEntry("checkedRuleCnt", INVENTORY.size());
    }

    @Test
    @DisplayName("판정은 서버가 낸다 : 위반 확인, 미검증, 정상을 구분하고 도는 중이나 건너뜀, 검사하지 않는 작업은 판정하지 않는다. 할 일은 사람이 적어 둔 글이다")
    void verdict() {
        String clean = "{" + checks(INVENTORY) + ", \"recons\": [{\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"compared\": 5, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_INBOUND_PLAN\","
                + " \"compared\": 2, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_TRANSFER\", \"compared\": 2, \"differences\": 0}, {\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_FREEBIE\", \"compared\": 1, \"differences\": 0}]}";
        assertThat(run("INV_RECON", "SUCCEEDED", clean).summary()).containsEntry("verdict", "정상");
        Rows bad = run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + "}");
        assertThat(bad.summary()).containsEntry("verdict", "위반 확인");
        assertThat(bad.rows()).allSatisfy(x -> assertThat(x.get("todo").toString()).isEqualTo(AiCatalog.guides().get(x.get("ruleCd").toString()).todo()).isNotBlank());
        assertThat(run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + "}").summary()).containsEntry("verdict", "위반은 찾지 못했으나 미검증 있음");
        assertThat(run("ORD_DAILY_CHECK", "FAILED", "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"status\": \"FAILED\", \"violations\": 2}]}").summary()).containsEntry("verdict", "위반 확인, 미검증도 있음");
        assertThat(run("SOME_JOB", "SUCCEEDED", "{\"checks\": [{\"rule\": \"X\", \"status\": \"UNVERIFIED\"}]}").summary()).containsEntry("verdict", "위반은 찾지 못했으나 미검증 있음");
        for (String s : List.of("RUNNING", "SKIPPED")) assertThat(run("INV_RECON", s, clean).summary()).as(s).containsEntry("verdict", null);
        assertThat(run("ORD_AUTO_PURCHASE_CONFIRM", "SUCCEEDED", null).summary()).containsEntry("verdict", null);
    }

    @Test
    @DisplayName("실패하거나 건너뛴 대사는 차이 0건이 아니라 비교하지 못한 것으로 알린다")
    void reconciliationNotCompared() {
        Rows r = run("INV_RECON", "PARTIALLY_FAILED", "{" + checks(INVENTORY) + ", \"recons\": [{\"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"runId\": 10, \"failed\": \"OTHER\"},"
                + " {\"type\": \"INTERNAL_RECONCILIATION_TRANSFER\", \"skipped\": \"같은 기준일 실행 있음\"}]}");
        assertThat(r.rows()).isEmpty();
        assertThat(note(r)).contains("재고 대사 1종은 실패해 비교하지 못했다", "재고 대사 1종은 같은 기준일에 이미 돌아").doesNotContain("차이 0건");
    }

    @Test
    @DisplayName("실패하거나 도는 중이라 일부 규칙만 돌았으면 돌지 않은 수를 알리고 통과라고 하지 않는다. 결과가 아예 없어도 같다")
    void notRun() {
        int all = INVENTORY.size();
        assertThat(note(run("INV_RECON", "FAILED", "{" + checks(INVENTORY.subList(0, 2)) + "}"))).contains("규칙 " + all + "개 가운데 " + (all - 2) + "개는 이 실행에서 확인하지 못했다. 통과한 것이 아니다.");
        assertThat(note(run("INV_RECON", "RUNNING", null))).contains("아직 도는 중", all + "개는 이 실행에서 확인하지 못했다");
        assertThat(note(run("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + "}"))).isEqualTo("rows에는 위반이 있는 규칙만 있다. 재고 대사 4종은 이 실행에서 돌지 않았다. 차이가 없는 것이 아니다.");
        // 규칙마다 상태가 있는 결과: 목록에 있어도 미검증은 확인하지 못한 것이다
        Rows part = run("ORD_DAILY_CHECK", "FAILED", "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"status\": \"PASSED\", \"violations\": 0}, {\"rule\": \"GRADE_DISCOUNT_SUM\", \"status\": \"UNVERIFIED\"}]}");
        assertThat(part.rows()).isEmpty();
        assertThat(part.summary()).containsEntry("checkedRuleCnt", 1);
        assertThat(note(part)).contains("개는 이 실행에서 확인하지 못했다. 통과한 것이 아니다.");
        assertThat(note(run("SYS_DAILY_CHECK", "SUCCEEDED", "{" + checks(SystemDailyCheckService.RULES) + "}"))).isEqualTo("rows에는 위반이 있는 규칙만 있다.");
    }

    @Test
    @DisplayName("규칙은 다 돌고 재고 대사 앞이나 도중에 멈췄으면 돌지 않은 대사 수를 알린다. 대사의 종류는 대사 서비스의 목록과 같다")
    void reconciliationNotRun() {
        String one = ", \"recons\": [{\"new\": 0, \"type\": \"INTERNAL_RECONCILIATION_COMMITMENT\", \"runId\": 10, \"compared\": 5, \"differences\": 0}]";
        assertThat(note(run("INV_RECON", "ABORTED", "{" + checks(INVENTORY) + one + "}"))).contains("재고 대사 1종을 비교해", "재고 대사 3종은 이 실행에서 돌지 않았다");
        InventoryReconService service = new InventoryReconService(null, null, null, mock(ReconMapper.class), null, null, null, mock(PlatformTransactionManager.class));
        List<?> specs = (List<?>) ReflectionTestUtils.getField(service, "specs");
        assertThat(specs).extracting(x -> (Object) ReflectionTestUtils.invokeMethod(x, "typeCd")).containsExactlyInAnyOrderElementsOf(BatchTools.RECON_TYPES);
    }

    @Test
    @DisplayName("실행 이력: 성공한 실행이라도 위반이 나온 검사와 확인하지 못한 검사의 수를 준다. 검사하지 않는 작업, 건너뛴 실행, 도는 실행은 비운다 ")
    void historyShowsViolations() {
        int all = INVENTORY.size();
        Rows r = history(Map.of(), view("INV_RECON", "SUCCEEDED", "{" + checks(INVENTORY) + ", " + RECONS + "}"),
                view("SYS_DAILY_CHECK", "SUCCEEDED", "{" + checks(SystemDailyCheckService.RULES) + "}"),
                view("INV_RECON", "FAILED", "{" + checks(INVENTORY.subList(0, 2)) + "}"),
                view("INV_RECON", "SKIPPED", null), view("INV_RECON", "RUNNING", null), view("PRD_PRICE_APPLY", "SUCCEEDED", null));
        assertThat(r.rows()).extracting(x -> x.get("violatedCnt") + "/" + x.get("unverifiedCnt")).containsExactly("1/0", "0/0", "0/" + (all - 2 + BatchTools.RECON_TYPES.size()), "null/null", "null/null", "null/null");
        assertThat(note(r)).contains("검사를 통과했다는 뜻이 아니다");
        assertThat(history(Map.of("checksOnly", "Y")).conditions()).containsEntry("checksOnly", "매일 검증과 재고 대사만");
        assertThat(history(Map.of("status", "PROBLEM")).conditions()).containsEntry("status", "일부 실패, 실패, 중단");
        assertThat(history(Map.of("status", "FAILED")).rows()).isEmpty();
        assertThat(BatchTools.CHECK_JOBS).containsExactlyInAnyOrder("ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "DLV_DAILY_CHECK", "INV_RECON", "MBR_WITHDRAWAL_BATCH", "PRD_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK");
    }

    @Test
    @DisplayName("실행 이력: 오늘 돌지 않은 검사 작업의 이름을 알린다. 건너뛴 것은 돈 것이 아니고, 모두 돌았거나 검사하지 않는 작업을 물으면 알리지 않는다")
    void historyShowsNotStarted() {
        String one = note(history(Map.of("checksOnly", "Y"), view("INV_RECON", "SUCCEEDED", "{}"), view("SYS_DAILY_CHECK", "SKIPPED", null)));
        assertThat(one).contains("오늘 아직 돌지 않은 검사 작업: ", "SYS_DAILY_CHECK", "PAY_DAILY_CHECK", "통과한 것이 아니다").doesNotContain("INV_RECON");
        assertThat(note(history(Map.of(), BatchTools.CHECK_JOBS.stream().map(j -> view(j, "FAILED", "{}")).toArray(RunView[]::new)))).doesNotContain("돌지 않은 검사 작업");
        assertThat(note(history(Map.of("jobCd", "PAY_DAILY_CHECK")))).contains("검사 작업: PAY_DAILY_CHECK(등록된 작업이 없음). 통과한");
        assertThat(note(history(Map.of("jobCd", "PRD_PRICE_APPLY")))).doesNotContain("돌지 않은 검사 작업");
    }

    /** late면 감시 기준으로 늦은 작업 */
    private static JobView job(String cd, String schedule, boolean late, String lastStatus, LocalDateTime lastStartedAt) {
        JobView j = new JobView();
        j.jobCd = cd;
        j.jobNm = "이름 " + cd;
        j.useYn = "Y";
        j.scheduleDesc = schedule;
        j.jobDesc = late ? "늦음" : null;
        if (lastStatus != null) {
            j.lastRun = view(cd, lastStatus, null);
            j.lastRun.startedAt = lastStartedAt;
        }
        return j;
    }

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 24, 9, 0), YESTERDAY = LocalDateTime.of(2026, 12, 23, 5, 30);

    /** 오늘 09:00에 돈 작업이 하나도 없을 때, 물은 작업의 안내 */
    private static String notStarted(String jobCd, JobView... jobs) {
        BatchAdminService batches = mock(BatchAdminService.class);
        when(batches.jobs()).thenReturn(List.of(jobs));
        when(batches.overdue(any())).thenAnswer(i -> i.<JobView>getArgument(0).jobDesc != null);   // 늦었는지의 계산은 BatchOverdueTest
        when(batches.checkLine()).thenReturn(LINE);
        when(batches.runsWithResult(any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(new RunPage(1, 20, 0, List.of()));
        return note(new BatchTools(batches, mock(StockExceptionService.class), AiCatalog.guides(), mock(CodeCache.class), Clock.fixed(NOW.atZone(java.time.ZoneId.systemDefault()).toInstant(), java.time.ZoneId.systemDefault())).all().get(1).query()
                .run(new Call(new AiSubject.Admin(1, 1), Map.of("jobCd", jobCd), null, null)));
    }

    /** 검증 전용 줄에서 도는 작업. 회원 탈퇴 확정은 여기 없다 */
    private static final Set<String> LINE = Set.of("ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "DLV_DAILY_CHECK", "INV_RECON", "PRD_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK");

    @Test
    @DisplayName("오늘 돌지 않은 검사 작업의 까닭: 늦음, 정해진 때 전, 정해진 때가 지남, 사용 중지, 기록 없음, 건너뛰기만 함. 정해진 때와 마지막 시작, 지금 시각도 준다 ")
    void notStartedReasons() {
        String pay = "PAY_DAILY_CHECK";
        assertThat(notStarted(pay, job(pay, "매일 05:30", true, "SUCCEEDED", YESTERDAY))).contains("이름 PAY_DAILY_CHECK(늦음, 정해진 때 매일 05:30, 마지막 시작 2026-12-23T05:30", "지금은 2026-12-24T09:00");
        assertThat(notStarted(pay, job(pay, "매일 09:01", false, "SUCCEEDED", YESTERDAY))).contains("(오늘 정해진 때 전, 정해진 때 매일 09:01");
        // 어제 낮에 손으로 다시 돌린 작업: 감시 기준으로는 늦지 않아도 새벽 실행이 빠졌다
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, "SUCCEEDED", LocalDateTime.of(2026, 12, 23, 14, 0)))).contains("(오늘 정해진 때가 지났는데 돌지 않음. 감시 기준으로는 아직 늦지 않음,");
        assertThat(notStarted(pay, job(pay, "1시간마다", false, "SUCCEEDED", YESTERDAY))).contains("(감시 기준으로는 아직 늦지 않음,");
        JobView stopped = job(pay, "매일 05:30", true, "SUCCEEDED", YESTERDAY);
        stopped.useYn = "N";
        assertThat(notStarted(pay, stopped)).contains("(사용 중지,");
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, null, null))).contains("(실행 기록이 없음, 정해진 때 매일 05:30, 마지막 시작 없음)");
        assertThat(notStarted(pay, job(pay, "매일 05:30", false, "SKIPPED", NOW.minusHours(3)))).contains("(오늘은 건너뛰기만 함,");
        assertThat(notStarted(pay)).contains("PAY_DAILY_CHECK(등록된 작업이 없음)");
    }

    @Test
    @DisplayName("검증 전용 줄의 작업끼리만 기다린다고 본다. 회원 탈퇴 확정은 기다리지도, 기다리게 하지도 않는다 (감시와 같음)")
    void waitingOnlyInCheckLine() {
        String waiting = "다른 검사가 도는 중", withdrawal = "MBR_WITHDRAWAL_BATCH";
        JobView pay = job("PAY_DAILY_CHECK", "매일 05:30", true, "SUCCEEDED", YESTERDAY), late = job(withdrawal, "매일 03:00", true, "SUCCEEDED", YESTERDAY);
        JobView recon = job("INV_RECON", "매일 01:00", false, "RUNNING", NOW), withdrawing = job(withdrawal, "매일 03:00", false, "RUNNING", NOW);
        assertThat(notStarted("PAY_DAILY_CHECK", pay, recon)).contains(waiting).doesNotContain("(늦음");
        assertThat(notStarted("PAY_DAILY_CHECK", job("PAY_DAILY_CHECK", "매일 05:30", false, "SUCCEEDED", YESTERDAY), recon)).contains(waiting);
        assertThat(notStarted("PAY_DAILY_CHECK", job("PAY_DAILY_CHECK", "매일 09:30", false, "SUCCEEDED", YESTERDAY), recon)).contains("(오늘 정해진 때 전").doesNotContain(waiting);
        assertThat(notStarted(withdrawal, late, recon)).contains("(늦음").doesNotContain(waiting);
        assertThat(notStarted("PAY_DAILY_CHECK", pay, withdrawing)).contains("(늦음").doesNotContain(waiting);
        assertThat(BatchTools.CHECK_JOBS).containsAll(LINE);
    }

    @Test
    @DisplayName("끝까지 확인했는지는 무결성 관제와 같은 판정을 쓴다: 상태가 미검증이거나, 읽지 못한 구간이 있거나, 위반 수가 없으면 확인하지 못한 것이다")
    void sameJudgementAsIntegrity() {
        String some = "{\"checks\": [{\"rule\": \"REMOTE_AREA_FEE\", \"violations\": 0}, {\"rule\": \"A\", \"status\": \"PASSED\", \"violations\": 0}, {\"rule\": \"B\", \"status\": \"VIOLATED\", \"violations\": 2},"
                + " {\"rule\": \"C\", \"status\": \"UNVERIFIED\"}, {\"rule\": \"D\", \"violations\": 0, \"rowsSeen\": 5, \"rowsTotal\": 9}, {\"rule\": \"E\", \"violations\": 0, \"failedSlices\": \"2\"}]}";
        Rows r = run("ORD_DAILY_CHECK", "SUCCEEDED", some);
        assertThat(r.summary()).containsEntry("checkedRuleCnt", 3);
        assertThat(r.rows()).extracting(x -> x.get("ruleCd") + "=" + x.get("count")).containsExactly("B=2");
        int expected = OrderDailyCheckService.RULES.size() + OrderDailyCheckService.COMPUTED_RULES.size() + SumChecks.ORDER.size();
        assertThat(note(r)).contains("규칙 " + expected + "개 가운데 " + (expected - 1) + "개는 이 실행에서 확인하지 못했다");
    }

    @Test
    @DisplayName("작업마다 돌아야 하는 규칙이 코드의 규칙 목록과 같다. 다르면 돌지 않은 수를 잘못 말한다")
    void rulesByJob() {
        Map<String, List<String>> code = Map.of("ORD_DAILY_CHECK", all(Stream.concat(OrderDailyCheckService.RULES.stream(), OrderDailyCheckService.COMPUTED_RULES.stream()).toList(), SumChecks.ORDER), "PAY_DAILY_CHECK", all(PaymentDailyCheckService.RULES, SumChecks.PAYMENT), "DLV_DAILY_CHECK", DeliveryDailyCheckService.ALL_RULES,
                "INV_RECON", INVENTORY, "MBR_WITHDRAWAL_BATCH", MemberWithdrawalBatchService.CHECK_RULES, "PRD_DAILY_CHECK", ProductDisplayBatchService.RULES,
                "SYS_CODE_DAILY_CHECK", CodeDailyCheckService.RULES, "SYS_DAILY_CHECK", SystemDailyCheckService.RULES);
        code.forEach((job, rules) -> assertThat(BatchTools.RULES.get(job)).as(job).containsExactlyInAnyOrderElementsOf(rules));
    }

    @Test
    @DisplayName("오류 요약의 내부 번호는 짧아도 가린다. 무엇이 실패했는지와 건수는 남는다 ")
    void errorSummaryHidesIds() {
        assertThat(BatchTools.safe("실패 2건: ORDER:17 BusinessException, CONSENT_MEMBER:3 IllegalStateException")).isEqualTo("실패 2건: ORDER BusinessException, CONSENT_MEMBER IllegalStateException");
        assertThat(BatchTools.safe("실패 1건: PAYMENT:20261213-3792MA001 PG_NO_RESPONSE")).isEqualTo("실패 1건: PAYMENT PG_NO_RESPONSE");
        assertThat(BatchTools.safe("실패 1건: PAYMENT:20261219-9VMEMM001 PG_NO_RESPONSE")).isEqualTo("실패 1건: PAYMENT PG_NO_RESPONSE");
        assertThat(BatchTools.safe("실패 1건: WEBHOOK:3 TARGET_MISMATCH")).isEqualTo("실패 1건: WEBHOOK TARGET_MISMATCH");
        assertThat(BatchTools.safe("실패 1건: COUPON_PACK_ITEM:5:MEMBER:31 UNCLEAR")).isEqualTo("실패 1건: COUPON_PACK_ITEM:MEMBER UNCLEAR");
        assertThat(BatchTools.safe("실패 2건: RULE:ITEM_PRICE_OWNERSHIP QueryTimeoutException, tracking_resumed QueryTimeoutException")).isEqualTo("실패 2건: RULE:ITEM_PRICE_OWNERSHIP QueryTimeoutException, tracking_resumed QueryTimeoutException");
    }

    @Test
    @DisplayName("오류 요약은 보내도 되는 것만 남긴다: 모양이 다른 번호, 이름, 이메일, 전화번호, 상품명은 모델에 가지 않는다 ")
    void errorSummaryKeepsOnlyTheAllowed() {
        for (String s : List.of("BusinessException: 김하늘 님의 주문 20261219-ABCDEF를 찾지 못함", "실패 1건: ORDER:7f3a-b2 김하늘", "주문 A1B2C3 hong.gildong@shop.test 010-1234-5678", "IllegalStateException: orderId=17, paymentKey=tviva_20", "실패 1건: MEMBER:M0837965194 KIM123",
                "DuplicateKeyException: 1062 Duplicate entry ? for key ?; HONG GILDONG", "실패 1건: STYLE:MW26FWCT101 FILE:styles/1/a.webp FILE_REMAINS",
                "실패 1건: FILE:hong_gildong FILE_REMAINS", "실패 1건: STYLE:BLACK_JACKET BusinessException", "실패 1건: ORDER:ABCDEF BusinessException"))
            assertThat(BatchTools.safe(s)).as(s).doesNotContainPattern("[0-9]{2}|[0-9](?!건)|@|=|/").doesNotContain("김하늘", "ABCDEF", "HONG", "GILDONG", "hong", "BLACK", "tviva", "orderId", "KIM", "webp");
        assertThat(BatchTools.safe("BusinessException: 김하늘 님의 주문")).isEqualTo("BusinessException");
        assertThat(BatchTools.safe("1205: Lock wait timeout exceeded; order 17")).isEqualTo("DB 오류 번호 1205");
        assertThat(BatchTools.safe("표식-가나다\"}]")).isEqualTo(BatchTools.HIDDEN_ERROR);
        assertThat(BatchTools.safe(null)).isNull();
    }

    @Test
    @DisplayName("배치가 스스로 적는 까닭은 그대로 읽힌다")
    void errorSummaryKeepsTheReason() {
        assertThat(BatchTools.safe("진행 없음 한도 초과")).isEqualTo("진행 없음 한도 초과");
        assertThat(BatchTools.safe("작업 사용 중지 (USE_YN = N)")).isEqualTo("작업 사용 중지 (USE_YN)");
        assertThat(BatchTools.safe("같은 기준 일자 실행이 이미 있음 ")).isEqualTo("같은 기준 일자 실행이 이미 있음");
        assertThat(BatchTools.safe("실행 제한 시간이 지나 남은 규칙을 돌리지 않음")).isEqualTo("실행 제한 시간이 지나 남은 규칙을 돌리지 않음");
        assertThat(BatchTools.safe("작업 잠금이 다른 실행으로 넘어가 남은 대상을 처리하지 않음")).isEqualTo("작업 잠금이 다른 실행으로 넘어가 남은 대상을 처리하지 않음");
        assertThat(BatchTools.safe("시간 한도로 멈춤, 남은 501건")).isEqualTo("시간 한도로 멈춤, 남은 501건");
        assertThat(BatchTools.safe("잠금 대기로 건너뜀 1건")).isEqualTo("잠금 대기로 건너뜀 1건");
        assertThat(BatchTools.safe("시간 한도로 멈춤, 남은 1,234건")).isEqualTo("시간 한도로 멈춤, 남은 1234건");
        assertThat(BatchTools.safe("실패 1건: RECON:INTERNAL_RECONCILIATION_TRANSFER BusinessException, SIGNAL:OVERDUE_INBOUND_PLAN BusinessException")).contains("INTERNAL_RECONCILIATION_TRANSFER", "OVERDUE_INBOUND_PLAN");
        assertThat(BatchTools.safe("3건 가운데 1건 실패")).isEqualTo(BatchTools.HIDDEN_ERROR);
        assertThat(BatchTools.safe("남은 대상을 처리하지 못함 3건")).as("모르는 낱말이 섞이면 문장을 토막 내 남기지 않는다").isEqualTo(BatchTools.HIDDEN_ERROR);
    }

    @Test
    @DisplayName("규칙을 검사하지 않는 작업은 전과 같은 안내")
    void otherJob() {
        assertThat(note(run("PRD_PRICE_APPLY", "SUCCEEDED", "{\"md_alerts\": []}"))).isEqualTo("규칙을 검사하는 작업이 아니거나 검사 결과가 남지 않았다.");
    }

    // ------------------------------------------------------------------ 자료 검증 결과 (data_checks)

    private static final LocalDateTime READ_AT = LocalDateTime.of(2026, 12, 27, 16, 0);

    private static com.shop.ops.IntegrityService.Rule rule(String domain, String cd, com.shop.ops.IntegrityService.Status s, com.shop.ops.IntegrityService.Why why, Long violations, LocalDateTime at) {
        return new com.shop.ops.IntegrityService.Rule(domain, "JOB", cd, s, why, violations, cd + "의 뜻", null, null, null, null, at, false, null);
    }

    private static Map<String, Object> domain(String cd, com.shop.ops.IntegrityService.Status s, long unverified, long notBuilt, Long open, com.shop.ops.IntegrityService.Rule... rules) {
        Map<String, Object> m = new java.util.LinkedHashMap<>(Map.of("domain", cd, "status", s, "unverifiedCnt", unverified, "notBuiltCnt", notBuilt, "rules", List.of(rules)));
        if (open != null) m.put("openExceptionCnt", open);
        return m;
    }

    @SafeVarargs
    private static Rows dataChecks(Map<String, Object> args, boolean stale, Map<String, Object>... domains) {
        var integrity = mock(com.shop.ops.IntegrityService.class);
        when(integrity.view()).thenReturn(new com.shop.ops.OpsReader.Reading<>(domains.length == 0 ? null : Map.of("domains", List.of(domains), "stockExceptions", List.of(
                Map.of("statusCd", "CHECKING", "firstDetectedAt", LocalDateTime.of(2026, 12, 6, 9, 0, 1), "lastDetectedAt", LocalDateTime.of(2026, 12, 7, 1, 0, 1)),
                Map.of("statusCd", "CHECKING", "firstDetectedAt", LocalDateTime.of(2026, 12, 9, 9, 0, 1), "lastDetectedAt", LocalDateTime.of(2026, 12, 9, 9, 0, 1)),
                Map.of("statusCd", "ADJUSTED", "firstDetectedAt", LocalDateTime.of(2026, 12, 1, 9, 0, 1), "lastDetectedAt", LocalDateTime.of(2026, 12, 20, 9, 0, 1)))), READ_AT, stale));
        var tool = new BatchTools(mock(BatchAdminService.class), mock(StockExceptionService.class), Map.of(), mock(CodeCache.class),
                Clock.fixed(READ_AT.atZone(java.time.ZoneId.systemDefault()).toInstant(), java.time.ZoneId.systemDefault()), integrity).all().getLast();
        assertThat(tool.name()).isEqualTo("data_checks");
        assertThat(tool.menu()).isEqualTo("SYS_BATCH");
        assertThat(AgentTexts.labels().keySet()).containsAll(tool.fields());
        Rows r = tool.query().run(new Call(new AiSubject.Admin(1, 1), args, null, null));
        assertThat(r.rows()).allSatisfy(x -> assertThat(tool.fields()).containsAll(x.keySet()));
        assertThat(tool.fields()).containsAll(r.summary().keySet());
        return r;
    }

    @Test
    @DisplayName("자료 검증: 오래된 결과에 위반이 없었어도 정상이라고 하지 않고, 결과의 때와 지난 날수를 함께 준다. 기록이 없으면 모른다고 한다")
    void dataChecksDoNotCallOldResultsNormal() {
        var S = com.shop.ops.IntegrityService.Status.UNVERIFIED;
        LocalDateTime old = READ_AT.minusDays(8);
        Rows r = dataChecks(Map.of(), false,
                domain("ORDER", S, 2, 1, null, rule("ORDER", "A", S, com.shop.ops.IntegrityService.Why.OUTDATED, 0L, old), rule("ORDER", "B", S, com.shop.ops.IntegrityService.Why.OUTDATED, 0L, old), rule("ORDER", "C", S, com.shop.ops.IntegrityService.Why.NOT_BUILT, null, null)),
                domain("PAYMENT", S, 1, 0, null, rule("PAYMENT", "D", S, com.shop.ops.IntegrityService.Why.NEVER_RUN, null, null)),
                domain("PRODUCT", com.shop.ops.IntegrityService.Status.NORMAL, 0, 0, null, rule("PRODUCT", "E", com.shop.ops.IntegrityService.Status.NORMAL, null, 0L, READ_AT.minusHours(10))));
        assertThat(r.rows().get(0)).containsEntry("area", "주문").containsEntry("verdict", "마지막 결과에 위반은 없었으나 오래되어 지금은 모름").containsEntry("ageDays", 8L).containsEntry("passedCnt", 0L).containsEntry("pastPassedCnt", 2L).containsEntry("notBuiltCnt", 1L);
        assertThat(r.rows().get(0).get("resultAt").toString()).startsWith("2026-12-19");
        assertThat(r.rows().get(1)).containsEntry("verdict", "검증한 기록이 없어 모름").containsEntry("resultAt", null);
        assertThat(r.rows().get(2)).containsEntry("verdict", "정상");
        assertThat(r.summary()).containsEntry("verdict", "정상이라고 할 수 없음").containsEntry("ruleCnt", 5L).containsEntry("passedCnt", 1L).containsEntry("pastPassedCnt", 2L).containsEntry("unverifiedCnt", 3L)
                .containsEntry("violatedCnt", 0L).containsEntry("notBuiltCnt", 1L).containsEntry("noResultAreas", "결제와 환불");
        assertThat(r.rows()).extracting(x -> x.get("ruleCnt")).containsExactly(3, 1, 1);
    }

    @Test
    @DisplayName("자료 검증: 위반은 규칙의 뜻과 건수로 주고, 오래된 위반은 지금도 남았는지 모른다고 한다. 확인 중인 재고 예외도 위반이다")
    void dataChecksShowViolations() {
        var D = com.shop.ops.IntegrityService.Status.DEFECT;
        Rows r = dataChecks(Map.of(), false, domain("ORDER", D, 0, 0, null, rule("ORDER", "A", D, com.shop.ops.IntegrityService.Why.OUTDATED, 3L, READ_AT.minusDays(8))),
                domain("PAYMENT", D, 0, 0, null, rule("PAYMENT", "B", D, null, 2L, READ_AT.minusHours(9))), domain("STOCK", D, 0, 0, 5L, rule("STOCK", "C", com.shop.ops.IntegrityService.Status.NORMAL, null, 0L, READ_AT.minusHours(15))));
        assertThat(r.rows()).extracting(x -> x.get("verdict")).containsExactly("위반 확인. 오래된 결과라 지금도 남아 있는지는 모름", "위반 확인", "확인 중인 재고 예외가 남아 있음");
        assertThat(r.rows()).extracting(x -> x.get("detail")).containsExactly("A의 뜻 (3건)", "B의 뜻 (2건)", "확인 중인 재고 예외 (5건, 처음 찾은 때 2026-12-06T09:00:01, 마지막으로 찾은 때 2026-12-09T09:00:01)");
        assertThat(r.rows()).extracting(x -> x.get("violatedCnt")).containsExactly(1, 1, 0);
        assertThat(r.summary()).containsEntry("violatedCnt", 2L).containsEntry("noResultAreas", null);
        // 오래됐다는 표시가 없어도 결과가 며칠 전 것이면 지금도 남았는지 모른다 (12-27 실제 답: 7일 전 실패한 실행의 위반)
        assertThat(dataChecks(Map.of(), false, domain("ORDER", D, 0, 0, null, rule("ORDER", "A", D, com.shop.ops.IntegrityService.Why.RUN_FAILED, 1L, READ_AT.minusDays(7)))).rows().getFirst().get("verdict").toString()).contains("지금도 남아 있는지는 모름");
    }

    @Test
    @DisplayName("자료 검증: 물은 영역만 주고, 모두 통과했을 때만 정상이며, 읽지 못하면 0줄이 아니라 실패다")
    void dataChecksOneAreaAndFailure() {
        var N = com.shop.ops.IntegrityService.Status.NORMAL;
        var order = domain("ORDER", N, 0, 0, null, rule("ORDER", "A", N, null, 0L, READ_AT.minusHours(10)));
        var stock = domain("STOCK", com.shop.ops.IntegrityService.Status.UNVERIFIED, 0, 0, 0L, rule("STOCK", "B", N, null, 0L, READ_AT.minusHours(10)));   // 규칙은 통과했으나 대사가 끝나지 않음
        Rows one = dataChecks(Map.of("area", "ORDER"), false, order, stock);
        assertThat(one.rows()).hasSize(1);
        assertThat(one.summary()).containsEntry("verdict", "정상");
        assertThat(dataChecks(Map.of(), false, order, stock).rows().get(1)).containsEntry("verdict", "위반은 찾지 못했으나 미검증 있음");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> dataChecks(Map.of(), true)).isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> dataChecks(Map.of(), true, order)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("지난주는 최근 7일이 아니라 월요일~일요일이다. 이번 주와 이번 달은 오늘까지이고, days와 함께 말하면 받지 않는다")
    void namedPeriods() {
        BatchAdminService batches = mock(BatchAdminService.class);
        StockExceptionService exceptions = mock(StockExceptionService.class);
        when(batches.runsWithResult(any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(new RunPage(1, 20, 0, List.of()));
        Clock sunday = Clock.fixed(READ_AT.atZone(java.time.ZoneId.systemDefault()).toInstant(), java.time.ZoneId.systemDefault());   // 2026-12-27 일요일
        var tools = new BatchTools(batches, exceptions, AiCatalog.guides(), mock(CodeCache.class), sunday).all();
        for (var tool : List.of(tools.get(1), tools.get(3))) {
            java.util.function.Function<Map<String, Object>, List<Object>> asked = args -> {
                Map<String, Object> cond = tool.query().run(new Call(new AiSubject.Admin(1, 1), args, null, null)).conditions();
                return List.of(cond.get("from").toString(), cond.get("to").toString());
            };
            assertThat(asked.apply(Map.of("period", "LAST_WEEK"))).as(tool.name()).containsExactly("2026-12-14", "2026-12-20");
            assertThat(asked.apply(Map.of("period", "THIS_WEEK"))).containsExactly("2026-12-21", "2026-12-27");
            assertThat(asked.apply(Map.of("period", "LAST_MONTH"))).containsExactly("2026-11-01", "2026-11-30");
            assertThat(asked.apply(Map.of("period", "THIS_MONTH"))).containsExactly("2026-12-01", "2026-12-27");
            assertThat(asked.apply(Map.of("period", "YESTERDAY"))).containsExactly("2026-12-26", "2026-12-26");
            assertThat(asked.apply(Map.of())).containsExactly("2026-12-21", "2026-12-27");
            assertThat(asked.apply(Map.of("days", 31))).containsExactly("2026-11-27", "2026-12-27");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> asked.apply(Map.of("period", "LAST_WEEK", "days", 7))).isInstanceOf(com.shop.ai.tool.AiTool.BadArgument.class);
        }
        org.mockito.Mockito.verify(exceptions).runs(null, java.time.LocalDate.of(2026, 12, 14), java.time.LocalDate.of(2026, 12, 20));
        assertThat(tools.get(1).query().run(new Call(new AiSubject.Admin(1, 1), Map.of("period", "LAST_WEEK"), null, null)).conditions().get("note").toString()).doesNotContain("오늘 아직");
    }
}
