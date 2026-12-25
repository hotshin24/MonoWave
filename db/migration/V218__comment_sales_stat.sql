-- V218__comment_sales_stat.sql: 상품 판매 일 집계의 취소 수량 설명을 설계 원본과 같게. 값과 형식은 그대로다.
-- V42가 세는 방법을 바꾸었고 설계 원본의 설명도 바뀌었는데 DB의 칸 설명만 옛 글이었다.
SET NAMES utf8mb4;

ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  MODIFY COLUMN CANCELED_QTY INT NOT NULL DEFAULT 0 COMMENT '취소 수량 | Cancel Quantity';
