-- 시즌 통계는 시즌 상품의 판매 집계를 모두 더하는데, 색인으로 찾은 뒤 표의 행을 한 줄씩 다시 읽어 170만 행에서 20초가 넘었다.
-- 더할 칸을 색인에 모두 담아 표를 다시 찾아가지 않는다. 표의 자료와 화면의 값은 그대로다
ALTER TABLE PRD_SKU_SALES_DAILY_STAT
  ADD KEY IX_PRD_SKU_SALES_DAILY_STAT_SEASON_SUM (STYLE_ID, SALES_DT, ORDER_QTY, ORDER_AMT, CANCELED_AMT, RETURNED_AMT, AGGREGATED_AT);
