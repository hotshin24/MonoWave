-- V369__comment_sales_stat_return.sql: 상품 판매 일 집계의 반품 수량과 반품 금액 설명을 설계 원본과 같게. 값과 형식은 그대로다.
-- V42가 세는 날을 바꾸었고 설계 원본의 설명도 바뀌었는데 DB의 칸 설명만 옛 글이었다. V218(취소 수량)과 같은 방식이다.
SET NAMES utf8mb4;

ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  MODIFY COLUMN RETURNED_QTY INT NOT NULL DEFAULT 0 COMMENT '반품 수량 | Return Quantity',
  MODIFY COLUMN RETURNED_AMT DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '반품 금액 (원화) | Return Amount (KRW)';
