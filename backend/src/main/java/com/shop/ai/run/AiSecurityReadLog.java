package com.shop.ai.run;

import com.shop.admin.domain.AccessLogRow;
import com.shop.admin.service.AccessLogWriter;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * 보안 분석이 접속 기록을 읽은 것을 접속 기록에 남긴다. 회의실의 부분으로 돌아도 같다.
 * AI는 요청이 끝난 뒤에 돌므로, 질문을 보낸 요청의 접속 주소를 접수 때 받아 둔 것(AiSubject.Admin)에서 적는다.
 */
@Component
public class AiSecurityReadLog {

    private final AccessLogWriter writer;
    private final Clock clock;

    AiSecurityReadLog(AccessLogWriter writer, Clock clock) {
        this.writer = writer;
        this.clock = clock;
    }

    /** 결제나 AI 영역만 읽은 호출은 접속 기록을 읽지 않았다 */
    boolean needed(Outcome o) {
        if (!o.tool().startsWith("security_")) return false;
        Object area = o.args().get("area"), rule = o.args().get("rule");
        return area != null ? area.equals("ADMIN_ACCESS") : rule == null || "SYS_PII_ACCESS_LOG".equals(com.shop.ai.agent.SecurityRules.of(rule.toString()).menu());
    }

    /** 부른 쪽의 트랜잭션 안에서 */
    void write(AiSubject.Admin me, Outcome o) {
        if (me.requestIp() == null) throw new IllegalStateException("요청의 접속 주소가 없음");   // 누가 읽었는지 남기지 못하면 읽은 것도 주지 않는다
        AccessLogRow r = new AccessLogRow();
        r.accessedAt = r.queryBaseAt = LocalDateTime.now(clock);
        r.adminUserId = me.adminUserId();
        r.adminSessionId = me.adminSessionId();
        r.accessIp = me.requestIp();
        r.accessTypeCd = "BULK_VIEW";
        r.screenFunctionCd = "SYS_PII_ACCESS_LOG";
        r.accessReasonCd = "SYSTEM_OPERATION";
        r.subjectTypeCd = "NONE";
        r.queryConditionCn = "AI 보안 분석, 기간=" + o.conditions().get("from") + "~" + o.conditions().get("to");
        r.subjectCnt = o.rows().size();
        writer.writeQueryTogether(r);
    }
}
