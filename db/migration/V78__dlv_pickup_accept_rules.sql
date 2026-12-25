-- V78__dlv_pickup_accept_rules.sql: 2차 테이블 0개, 앞 테이블 1개 고침
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

ALTER TABLE DLV_PICKUP_WAYBILL
  DROP CHECK CK_DLV_PICKUP_WAYBILL_PICKED_UP_AT,
  MODIFY COLUMN EXPECTED_DELIVERY_DT DATE NULL COMMENT '창고 도착 예정 일자 | Expected Warehouse Arrival Date';
