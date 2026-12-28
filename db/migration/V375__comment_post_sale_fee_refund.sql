-- V375__comment_post_sale_fee_refund.sql: 판매 후 환불 상세의 "돌려준 처음 배송비" 칸 설명을 설계 원본과 같게. 값과 형식, 제약은 그대로다.
-- 정산 (2026-12-28)로 뺐다가 돌려준 무료배송비도 이 칸에 적는다. V322의 설명은 처음 낸 배송비만 말했다. V369와 같은 방식이다.
SET NAMES utf8mb4;

ALTER TABLE CLM_POST_SALE_REFUND_DETAIL
  MODIFY COLUMN ORIGINAL_DELIVERY_FEE_REFUND_AMT DECIMAL(15,0) NOT NULL DEFAULT 0 COMMENT '돌려준 처음 배송비 | Original Delivery Fee Refund Amount';
