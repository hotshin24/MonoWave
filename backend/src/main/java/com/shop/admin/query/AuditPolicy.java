package com.shop.admin.query;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

/**
 * 감사 기록 조회의 점검 기준. 점검 기준은 공통코드 SYSTEM_POLICY에서 읽고,
 * 기간 상한·목록 크기는 {@link AuditProperties}.
 */
@Component
public class AuditPolicy {

    private final PolicyValues p;
    private final AuditProperties props;

    public AuditPolicy(PolicyValues p, AuditProperties props) {
        this.p = p;
        this.props = props;
    }

    public int defaultMonths() { return props.defaultMonths(); }

    public int maxMonths() { return props.maxMonths(); }

    public int targetMaxYears() { return props.targetMaxYears(); }

    public int pageDefaultSize() { return props.pageDefaultSize(); }

    public int pageMaxSize() { return props.pageMaxSize(); }

    public int summaryListLimit() { return props.summaryListLimit(); }

    /** PII_ACCESS_REVIEW_WORK_START_TIME  */
    public LocalTime workStartTime() { return p.time(PolicyKey.SYS_REVIEW_WORK_START_TIME); }

    /** PII_ACCESS_REVIEW_WORK_END_TIME  */
    public LocalTime workEndTime() { return p.time(PolicyKey.SYS_REVIEW_WORK_END_TIME); }

    /** PII_ACCESS_REVIEW_BULK_DOWNLOAD_CNT  */
    public int bulkDownloadCnt() { return p.number(PolicyKey.SYS_REVIEW_BULK_DOWNLOAD_CNT); }

    /** PII_ACCESS_REVIEW_LOGIN_FAILURE_CNT  */
    public int loginFailureCnt() { return p.number(PolicyKey.SYS_REVIEW_LOGIN_FAILURE_CNT); }

    /** PII_ACCESS_LOG_REVIEW_CYCLE 개월  */
    public int reviewCycleMonths() { return p.number(PolicyKey.SYS_REVIEW_CYCLE); }
}
