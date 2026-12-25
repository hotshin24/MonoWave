-- V215__prd_stat_canceled_comment.sql: 2차 테이블 0개, 앞 테이블 1개 고침
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  MODIFY COLUMN CANCELED_QTY INT NOT NULL DEFAULT 0 COMMENT '취소 수량 | Cancel Quantity';
