-- 기초 재고 목록과 세트 처리 목록은 원장의 드문 사유(기초 재고, 세트 풀기·되묶기)만 찾는데 사유로 시작하는 색인이 없어 기간 안의 원장을 모두 읽고 있었다.
-- 세트 처리의 기간은 업무 일자지만 사유만으로 행이 몇 줄 남지 않아 색인은 하나로 둔다. 목록의 조건, 건수, 순서는 그대로다.
ALTER TABLE INV_STOCK_LEDGER
  ADD KEY IX_INV_STOCK_LEDGER_REASON_CREATED_AT (STOCK_LEDGER_REASON_CD, CREATED_AT);
