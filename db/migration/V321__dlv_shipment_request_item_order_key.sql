-- V321__dlv_shipment_request_item_order_key.sql: 4차 테이블 0개, 앞 테이블 1개 고침
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

ALTER TABLE DLV_SHIPMENT_REQUEST_ITEM
  ADD UNIQUE KEY UK_DLV_SHIPMENT_REQUEST_ITEM_ID_ORDER_ITEM_ID (SHIPMENT_REQUEST_ITEM_ID, ORDER_ITEM_ID);
