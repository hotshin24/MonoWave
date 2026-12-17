package com.shop.batch;

import java.time.LocalDateTime;

/** 감시가 읽는 작업 행  */
public class MonitorJob {
    public long batchJobId;
    public String jobCd;
    public int expectedIntervalMinuteCnt;
    public String piiPurgeYn;
    public LocalDateTime lastAlertedAt;
    public String lastAlertReasonCd;
    /** 마지막 실행 시작 (건너뜀 포함). 실행 기록이 없으면 null  */
    public LocalDateTime lastStartedAt;
    public Long lastRunId;
    /** 다시 켠 시각. 멈춘 동안을 빠진 실행으로 보지 않게 한다  */
    public LocalDateTime useStatusChangedAt;
}
