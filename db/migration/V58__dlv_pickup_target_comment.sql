-- V58__dlv_pickup_target_comment.sql: 2차 테이블 0개, 앞 테이블 1개 고침
-- 단일 출처에서 만든다. 손으로 고치지 않는다.
 

SET NAMES utf8mb4;

ALTER TABLE DLV_PICKUP_REQUEST
  MODIFY COLUMN INTERNAL_PICKUP_TARGET_DT DATE NOT NULL COMMENT '내부 목표 회수 접수 일자 | Internal Pickup Booking Target Date';
