-- V299__comment_scm_bank_matched_table.sql: 3차 테이블 0개, 앞 테이블 1개 고침
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

ALTER TABLE SCM_SETTLEMENT_BANK_TRANSACTION
  MODIFY COLUMN MATCHED_TABLE_NM VARCHAR(64) NULL COMMENT '맞춘 테이블 물리명 | Matched Table Physical Name';
