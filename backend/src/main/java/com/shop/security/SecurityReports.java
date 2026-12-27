package com.shop.security;

import com.shop.security.SecuritySignals.Signal;
import com.shop.security.SecuritySignals.Verdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 보안 신호를 한 번에 모은다. AI의 도구, 보안 대시보드, 회의실이 이것 하나를 읽어 숫자와 판정이 갈리지 않는다.
 * 판정은 {@link SecuritySignals}가 하고 여기서는 볼 권한, 조회 실패, 보일 차례만 정한다.
 */
@Service
public class SecurityReports {

    /** 볼 권한은 이미 있는 메뉴의 조회 권한이다. AI는 관제 화면처럼 최고 관리자까지 본다: 막힌 도구 호출은 거기서도 최고 관리자만 본다 (OpsController) */
    public enum Area {
        ADMIN_ACCESS("관리자 로그인과 개인정보 접근", "SYS_PII_ACCESS_LOG"), PAYMENT("결제", "PAY_PAYMENT"), AI("AI 사용", "SYS_AI");

        public final String label, menu;

        Area(String label, String menu) {
            this.label = label;
            this.menu = menu;
        }
    }

    /** 확인하지 못한 까닭. 0건이나 "넘지 않음"과 섞이지 않게 따로 준다 */
    public enum Why { NOT_PERMITTED, FAILED }

    public record Line(Area area, Signal signal) {}

    public record Unchecked(Area area, Why why) {}

    /** @param over 기준을 넘은 규칙 @param within 넘지 않은 규칙 @param countOnly 승인된 기준이 없어 건수만 있는 것 @param unchecked 확인하지 못한 영역 */
    public record Totals(int over, int within, int countOnly, int unchecked) {}

    /** @param lines 기준을 넘은 것이 먼저다 @param notRecorded 기록이 없어 답할 수 없는 것 */
    public record Report(LocalDate from, LocalDate to, LocalDateTime asOf, Totals totals, List<Line> lines, List<Unchecked> unchecked, List<Signal> notRecorded) {}

    private static final Logger log = LoggerFactory.getLogger(SecurityReports.class);

    private final SecuritySignals signals;
    private final TransactionTemplate each;
    private final Clock clock;

    public SecurityReports(SecuritySignals signals, PlatformTransactionManager tm, Clock clock) {
        this.signals = signals;
        this.clock = clock;
        // 한 영역의 실패가 함께 쓰는 트랜잭션을 되돌림으로 만들지 않게 저장점에서 읽는다. 연결을 더 쓰지 않는다
        this.each = new TransactionTemplate(tm);
        this.each.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        this.each.setReadOnly(true);
    }

    /**
     * 오늘까지 days일.
     * @param areas 비면 모두
     * @param permissions 이 관리자의 "메뉴:동작". 볼 수 없는 영역은 읽지 않는다
     * @param superAdmin 지금 최고 관리자인가 (AdminAuthorization.isSuperAdmin)
     */
    public Report read(Set<Area> areas, int days, Collection<String> permissions, boolean superAdmin) {
        if (days < 1 || days > SecuritySignals.MAX_DAYS) throw new IllegalArgumentException("기간은 1~" + SecuritySignals.MAX_DAYS + "일이어야 합니다.");
        LocalDate to = LocalDate.now(clock);
        return read(areas, to.minusDays(days - 1L), to, permissions, superAdmin);
    }

    /** 정한 날부터 정한 날까지. 오늘 뒤이거나 너무 길면 IllegalArgumentException */
    public Report read(Set<Area> areas, LocalDate from, LocalDate to, Collection<String> permissions, boolean superAdmin) {
        LocalDateTime asOf = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
        if (from.isAfter(to) || to.isAfter(asOf.toLocalDate()) || ChronoUnit.DAYS.between(from, to) >= SecuritySignals.MAX_DAYS)
            throw new IllegalArgumentException("기간은 오늘까지 " + SecuritySignals.MAX_DAYS + "일 안이어야 합니다.");
        List<Line> lines = new ArrayList<>();
        List<Unchecked> unchecked = new ArrayList<>();
        for (Area a : Area.values()) {
            if (!areas.isEmpty() && !areas.contains(a)) continue;
            if (!permissions.contains(a.menu + ":READ") || a == Area.AI && !superAdmin) {
                unchecked.add(new Unchecked(a, Why.NOT_PERMITTED));
                continue;
            }
            try {
                each.execute(s -> switch (a) {
                    case ADMIN_ACCESS -> signals.adminAccess(from, to, asOf);
                    case PAYMENT -> signals.payments(from, to, asOf);
                    case AI -> signals.ai(from, to, asOf);
                }).forEach(s -> lines.add(new Line(a, s)));
            } catch (RuntimeException e) {
                if (Thread.currentThread().isInterrupted()) throw e;   // 멈춘 실행은 실패로 바꾸지 않는다
                log.warn("보안 신호를 읽지 못함 {} {}", a, e.getClass().getSimpleName());   // 오류 글에는 조회한 값이 들어 있을 수 있다
                unchecked.add(new Unchecked(a, Why.FAILED));
            }
        }
        lines.sort(java.util.Comparator.comparingInt(l -> order(l.signal())));   // 같은 순위면 읽은 차례 그대로
        return new Report(from, to, asOf, new Totals(count(lines, Verdict.FOUND), count(lines, Verdict.NONE), count(lines, Verdict.NO_STANDARD), unchecked.size()), List.copyOf(lines), List.copyOf(unchecked), signals.notRecorded());
    }

    private static int count(List<Line> lines, Verdict v) { return (int) lines.stream().filter(l -> l.signal().verdict() == v).count(); }

    private static int order(Signal s) {
        return switch (s.verdict()) {
            case FOUND -> 0;
            case NO_STANDARD -> s.count() != null && s.count() > 0 ? 1 : 3;
            case NONE -> 2;
            case NOT_RECORDED -> 4;
        };
    }
}
