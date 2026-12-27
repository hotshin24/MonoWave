package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.ai.agent.SecurityRules;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.security.SecurityReports;
import com.shop.security.SecurityReports.Area;
import com.shop.security.SecurityReports.Report;
import com.shop.security.SecurityReports.Totals;
import com.shop.security.SecurityReports.Why;
import com.shop.security.SecuritySignals;
import com.shop.security.SecuritySignals.Signal;
import com.shop.security.SecuritySignals.Verdict;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 보안 대시보드의 서버 판정. AI를 부르지 않으므로 AI가 꺼져 있어도 나온다. 접속 기록을 읽는 것이라 접속 기록에 남긴다  */
@RestController
@RequestMapping("/api/admin/security")
public class AdminSecurityController {

    /** @param count 기록이 없으면 null: 0건이 아니다 @param path 처리할 화면. 그 메뉴를 볼 수 없으면 null */
    public record Row(Area area, String areaNm, String code, String name, Verdict verdict, Long count, String unit, String basis, LocalDateTime lastAt, String action, String screen, String path) {}

    public record Missed(Area area, String areaNm, Why why) {}

    public record NotRecorded(String code, String name, String basis) {}

    public record View(LocalDate from, LocalDate to, LocalDateTime asOf, Totals totals, List<Row> lines, List<Missed> unchecked, List<NotRecorded> notRecorded) {}

    private final SecurityReports reports;
    private final AdminAuthorization auth;
    private final PiiAccessLogger accessLog;

    public AdminSecurityController(SecurityReports reports, AdminAuthorization auth, PiiAccessLogger accessLog) {
        this.reports = reports;
        this.auth = auth;
        this.accessLog = accessLog;
    }

    /** @param area 없으면 모두 @param days 오늘까지 며칠 (1~31) */
    @GetMapping("/signals")
    @AdminPermission(menu = "SYS_PII_ACCESS_LOG", action = "READ")
    @PiiQuery(type = "BULK_VIEW", fixedReason = "SYSTEM_OPERATION")
    public View signals(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Area area, @RequestParam(defaultValue = "7") int days, HttpServletRequest req) {
        if (days < 1 || days > SecuritySignals.MAX_DAYS) throw new BusinessException(ErrorCode.AUDIT_PERIOD_INVALID, "기간은 1일부터 " + SecuritySignals.MAX_DAYS + "일까지 고를 수 있습니다.");
        List<String> mine = auth.permissions(p.adminUserId());
        Report r = reports.read(area == null ? Set.of() : Set.of(area), days, mine, auth.isSuperAdmin(p.adminUserId()));
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "SYS_PII_ACCESS_LOG", PiiAccessLogger.Subject.NONE,
                "보안 점검, 기간=" + r.from() + "~" + r.to() + (area == null ? "" : ", 영역=" + area), r.lines().size());
        return new View(r.from(), r.to(), r.asOf(), r.totals(), r.lines().stream().map(l -> row(l.area(), l.signal(), mine)).toList(),
                r.unchecked().stream().map(u -> new Missed(u.area(), u.area().label, u.why())).toList(), r.notRecorded().stream().map(s -> new NotRecorded(s.code(), s.name(), s.basis())).toList());
    }

    private static Row row(Area a, Signal s, List<String> mine) {
        SecurityRules.Rule rule = SecurityRules.of(s.code());
        return new Row(a, a.label, s.code(), s.name(), s.verdict(), s.count(), rule == null ? null : rule.unit(), s.basis(), s.lastAt(), rule == null ? null : rule.action(), rule == null ? null : rule.screen(),
                rule != null && mine.contains(rule.menu() + ":READ") ? rule.path() : null);
    }
}
