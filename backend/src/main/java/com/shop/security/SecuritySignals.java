package com.shop.security;

import com.shop.admin.query.AdminAuditService;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.payment.PaymentPolicy;
import com.shop.security.SecuritySignalMapper.Count;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;










@Service
public class SecuritySignals {

    public static final int MAX_DAYS = 31;

    /** FOUND 기준에 걸린 것이 있음, NONE 없음, NO_STANDARD 승인된 기준이 없어 판정하지 않음, NOT_RECORDED 기록이 없어 확인하지 못함 */
    public enum Verdict { FOUND, NONE, NO_STANDARD, NOT_RECORDED }

    /**
     * @param code 신호의 이름표
     * @param count 건수. 기록이 없으면 null이다: 0건과 섞이지 않게 한다
     * @param basis 무엇을 어떤 기준으로 셌는가. 화면과 AI에 그대로 보인다
     * @param lastAt 마지막 시각. 알 수 없거나 0건이면 null
     */
    public record Signal(String code, String name, Long count, String basis, Verdict verdict, LocalDateTime lastAt) {}

    private static final Map<String, String> REJECTED = Map.of("SUBJECT", "이용자의 권한이 사라짐", "TOOL", "없는 도구를 부름", "ARGUMENT", "맞지 않는 값을 보냄", "PERMISSION", "권한이 없는 자료를 부름", "SCOPE", "담당 범위 밖의 자료를 부름");

    private final SecuritySignalMapper mapper;
    private final AdminAuditService audit;
    private final PaymentPolicy payments;
    private final PolicyValues policies;
    private final Clock clock;

    public SecuritySignals(SecuritySignalMapper mapper, AdminAuditService audit, PaymentPolicy payments, PolicyValues policies, Clock clock) {
        this.mapper = mapper;
        this.audit = audit;
        this.payments = payments;
        this.policies = policies;
        this.clock = clock;
    }

    /** 관리자 로그인과 개인정보 열람. 접속 기록 점검 화면과 같은 계산을 쓴다  */
    public List<Signal> adminAccess(LocalDate from, LocalDate to, LocalDateTime asOf) {
        check(from, to);
        AdminAuditService.Review r = audit.review(from, to, asOf);
        Map<String, Object> b = r.basis();
        return List.of(
                judged("ADMIN_LOGIN_AFTER_STREAK", "연속 실패 뒤 관리자 로그인 성공", r.loginAfterStreakCnt(), "같은 아이디가 " + b.get("loginFailureCnt") + "번 이상 이어서 실패한 뒤 2차 인증까지 성공한 묶음. 연속 실패의 묶음에도 들어 있다. 기간이 시작하기 전의 실패는 세지 않는다", null),
                judged("ADMIN_LOGIN_FAILURE_STREAK", "관리자 로그인 연속 실패", r.loginFailureStreakCnt(), "같은 아이디가 2차 인증 성공 없이 " + b.get("loginFailureCnt") + "번 이상 이어서 실패한 묶음. 기간이 시작하기 전의 실패는 세지 않는다", null),
                reviewOverdue(r, asOf),
                counted("ADMIN_LOGIN_FAILURE", "관리자 로그인 실패", r.loginFailureCnt(), "비밀번호와 2차 인증의 실패 건수", null),
                judged("PII_BULK_DOWNLOAD", "개인정보 대량 다운로드", r.bulkDownloadCnt(), "한 번에 " + b.get("bulkDownloadCnt") + "명 이상 내려받은 건수", null),
                judged("PII_OFF_HOURS", "업무 시간 밖 개인정보 처리", r.offHoursCnt(), "영업일 " + b.get("workStartTime") + "~" + b.get("workEndTime") + " 밖의 처리 건수", null),
                counted("PII_NO_PERMISSION", "권한 없는 개인정보 열람 시도", r.noPermissionCnt(), "개인정보 화면에서 권한이나 담당 범위가 없어 거절된 건수. 다른 화면의 거절은 기록이 없어 들어 있지 않다", null),
                counted("PII_ACCESS", "개인정보 처리", r.piiAccessCnt(), "조회, 가림 해제, 수정, 다운로드, 삭제에 성공한 건수", null));
    }

    /** 점검한 적이 없으면 늦었는지 알 수 없다: 0일로 보이지 않게 기록 없음으로 둔다 */
    private static Signal reviewOverdue(AdminAuditService.Review r, LocalDateTime asOf) {
        String code = "PII_REVIEW_OVERDUE", name = "접속 기록 점검 늦음";
        if (r.lastReview() == null) return missing(code, name, "접속 기록 점검을 마친 기록이 없어 늦었는지 알 수 없다");
        Object at = r.lastReview().get("loggedAt");
        long late = Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(r.nextReviewDueDt(), asOf.toLocalDate()));
        return judged(code, name, late, "마지막 점검에서 " + r.basis().get("reviewCycleMonths") + "개월이 지난 날부터 센 날수", at instanceof java.sql.Timestamp t ? t.toLocalDateTime() : (LocalDateTime) at);
    }

    /** 결제. 반복 실패의 기준은 결제를 막는 규칙(PaymentFailureGuard)과 같은 정책값이다 */
    public List<Signal> payments(LocalDate from, LocalDate to, LocalDateTime asOf) {
        check(from, to);
        LocalDateTime f = from.atStartOfDay(), t = until(to, asOf);
        long window = payments.failWindow().toSeconds();
        int limit = payments.failLimit(), ip = payments.failIpLimit();
        String within = payments.failWindow().toMinutes() + "분 안에 ";
        Map<String, Count> c = byCode(mapper.countPayments(f, t));
        return List.of(
                judged("PAYMENT_MEMBER_BURST", "같은 회원의 결제 반복 실패", mapper.countMemberBursts(f, t, limit - 1, window), within + limit + "번 이상 실패한 회원의 수"),
                judged("PAYMENT_CARD_BURST", "같은 카드의 결제 반복 실패", mapper.countCardBursts(f, t, limit - 1, window), within + limit + "번 이상 실패한 카드의 수"),
                judged("PAYMENT_IP_BURST", "같은 접속 주소의 결제 반복 실패", mapper.countIpBursts(f, t, ip - 1, window), within + ip + "번 이상 실패한 접속 주소의 수. 보관 기간이 지나 주소를 지운 결제는 세지 못한다"),
                judged("PAYMENT_ABNORMAL_APPROVAL", "이상 승인", c.get("ABNORMAL"), "취소나 실패로 끝난 뒤 승인되는 등 결제 규칙이 이상 승인으로 표시한 건수"),
                counted("PAYMENT_FAILURE", "결제 실패", c.get("FAILED"), "카드사 거절, 인증 실패, 저장 카드 오류, 금액 불일치의 건수"),
                counted("PAYMENT_UNKNOWN", "결과를 모르는 결제", c.get("UNKNOWN"), "이 기간에 시작해 지금도 결과가 확정되지 않은 건수"),
                counted("PAYMENT_EXCEPTION_OPEN", "처리하지 않은 결제 예외", c.get("EXCEPTION_OPEN"), "이 기간에 시작해 지금 사람의 확인을 기다리는 건수"));
    }

    /**
     * AI 사용. 도구 호출의 거절은 서버가 막은 수이지 공격을 알아낸 수가 아니다: 모델이 잘못 부른 것도 들어 있다.
     * 질문과 답의 글은 읽지 않는다.
     */
    public List<Signal> ai(LocalDate from, LocalDate to, LocalDateTime asOf) {
        check(from, to);
        LocalDateTime f = from.atStartOfDay(), t = until(to, asOf);
        List<Signal> out = new ArrayList<>();
        BigDecimal limit = new BigDecimal(policies.text(PolicyKey.AI_DAILY_COST_LIMIT));
        long over = mapper.sumDailyCost(f, t).stream().filter(d -> new BigDecimal(d.get("usd").toString()).compareTo(limit) >= 0).count();
        out.add(judged("AI_COST_LIMIT", "AI 하루 비용 상한 도달", over, "하루에 " + limit.stripTrailingZeros().toPlainString() + "달러 이상 쓴 날의 수", null));
        Map<String, Count> rejected = byCode(mapper.countToolRejections(f, t));
        for (String k : List.of("PERMISSION", "SCOPE", "TOOL", "ARGUMENT", "SUBJECT"))
            out.add(counted("AI_TOOL_REJECTED_" + k, "막은 AI 도구 호출: " + REJECTED.get(k), rejected.get(k), "기록된 호출 가운데 서버가 거절한 수. 공격이라는 뜻은 아니다"));
        long failed = mapper.countRunFailures(f, t).stream().mapToLong(x -> x.cnt).sum();
        out.add(counted("AI_RUN_FAILURE", "AI 실행 실패", failed, "답을 만들지 못하고 끝난 실행의 수", null));
        return out;
    }

    /** 물어볼 만하지만 기록이 없어 답할 수 없는 것. 없는 것을 "이상 없음"이라고 하지 않게 함께 준다 */
    public List<Signal> notRecorded() {
        return List.of(
                missing("MEMBER_LOGIN_FAILURE", "회원 로그인 실패의 날짜별 이력", "지금의 연속 실패 횟수와 잠금만 있고 지난 실패는 남지 않는다"),
                missing("OTHER_NO_PERMISSION", "개인정보 화면이 아닌 곳의 권한 거절", "거절만 하고 기록하지 않는다"),
                missing("AI_REQUEST_REFUSED", "받기 전에 거절한 AI 요청", "바쁘거나 하루 횟수를 넘겨 받지 않은 요청은 거절만 하고 기록하지 않는다"),
                missing("AI_PROMPT_INJECTION", "AI를 속이려는 글을 알아낸 기록", "글을 보고 공격인지 가리는 기록이 없다. 서버가 막은 도구 호출의 수만 있다"));
    }

    private void check(LocalDate from, LocalDate to) {
        if (from.isAfter(to) || to.isAfter(LocalDate.now(clock)) || from.plusDays(MAX_DAYS).isBefore(to.plusDays(1)))
            throw new IllegalArgumentException("기간은 오늘까지 " + MAX_DAYS + "일 안이어야 합니다.");
    }

    /** 오늘이면 조회 시각까지. 한 화면의 수가 서로 다른 순간을 세지 않게 부르는 쪽이 준 시각을 쓴다 */
    private static LocalDateTime until(LocalDate to, LocalDateTime asOf) {
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        return end.isAfter(asOf) ? asOf : end;
    }

    private static Map<String, Count> byCode(List<Count> l) { return l.stream().collect(Collectors.toMap(c -> c.code, Function.identity())); }

    private static Signal judged(String code, String name, Count c, String basis) { return judged(code, name, cnt(c), basis, at(c)); }

    private static Signal judged(String code, String name, long n, String basis, LocalDateTime at) { return new Signal(code, name, n, basis, n > 0 ? Verdict.FOUND : Verdict.NONE, at); }

    private static Signal counted(String code, String name, Count c, String basis) { return counted(code, name, cnt(c), basis, at(c)); }

    private static Signal counted(String code, String name, long n, String basis, LocalDateTime at) { return new Signal(code, name, n, basis, Verdict.NO_STANDARD, at); }

    private static Signal missing(String code, String name, String basis) { return new Signal(code, name, null, basis, Verdict.NOT_RECORDED, null); }

    private static long cnt(Count c) { return c == null ? 0 : c.cnt; }

    private static LocalDateTime at(Count c) { return c == null ? null : c.lastAt; }
}
