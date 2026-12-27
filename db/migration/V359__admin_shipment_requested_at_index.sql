-- 관리자 출고 목록은 상태를 고르지 않으면 요청 일시의 기간만으로 찾는다(기본 최근 7일). 이 칸으로 시작하는 색인이 없어 출고 요청 전체를 읽고 있었다.
-- 목록의 조건, 건수, 정렬은 그대로다.
ALTER TABLE DLV_SHIPMENT_REQUEST
  ADD KEY IX_DLV_SHIPMENT_REQUEST_REQUESTED_AT (REQUESTED_AT);
