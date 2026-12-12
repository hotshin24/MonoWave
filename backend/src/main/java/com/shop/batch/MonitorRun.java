package com.shop.batch;

import java.time.LocalDateTime;

/** 감시가 읽는 실행 중 행  */
public class MonitorRun {
    public long batchRunId;
    public long batchJobId;
    public String jobCd;
    public LocalDateTime startedAt;
    public LocalDateTime lastProgressAt;
    public int executionLimitMinuteCnt;
    public int noProgressLimitMinuteCnt;
}
