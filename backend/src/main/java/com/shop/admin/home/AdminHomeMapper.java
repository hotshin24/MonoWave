package com.shop.admin.home;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 홈 숫자. 이름·연락처는 읽지 않는다 */
@Mapper
public interface AdminHomeMapper {

    /** 기존 목록 size와 같은 최대 500건. 담당 창고 범위도 유지한다. */
    long countCheckingExceptionsCapped(@Param("warehouseIds") List<Long> warehouseIds);

    /** 공급 기한이 오늘보다 앞인 미출고 상품 수. 공급 기한 목록의 overdueCnt와 같다. */
    long countSupplyOverdue(@Param("today") LocalDate today);

    /** 환불 기한이 이날 이하인 끝나지 않은 환불 요청 수 (환불 요청 목록 dueBy 조건과 같음) */
    long countRefundsDue(@Param("dueBy") LocalDate dueBy);

    /** 날짜별 주문 처리 건수: 결제 완료 주문(테스트 계정 제외), 창고 출발 출고, 배송 완료 주문 상품, 구매 확정 주문 상품 */
    List<Map<String, Object>> orderFlow(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 최근 최종 실패 알림 (마지막 시도가 실패, 관리자 알림 포함). 회원·주문 번호는 고르지 않는다 */
    List<Map<String, Object>> recentFailedSends(@Param("from") LocalDateTime from, @Param("limit") int limit);

    long countFailedSends(@Param("from") LocalDateTime from);

    // ---- 운영 도우미의 현황 도구 (OperationsTools). 건수와 합계만 주고 번호와 사람을 고르지 않는다

    /** 주문 상태별 건수. 기간은 주문 일시이고 없으면 모든 주문 */
    List<Map<String, Object>> countOrdersByStatus(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 끝나지 않은 출고의 상태별 건수와, 그 가운데 도착 예정일이 지난 건수. 끝난 출고(배송 완료 등)는 세지 않는다 */
    List<Map<String, Object>> countOpenShipments(@Param("today") LocalDate today, @Param("warehouseIds") List<Long> warehouseIds);

    /** 창고별 재고 합계. styleNo가 있으면 그 상품만 */
    List<Map<String, Object>> sumStockByWarehouse(@Param("styleNo") String styleNo, @Param("warehouseIds") List<Long> warehouseIds);

    /** 기간에 팔린 수량보다 지금 주문 가능 수량(담당 창고의 합)이 적은 SKU를 많이 팔린 순으로 */
    List<Map<String, Object>> findSellingShort(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("warehouseIds") List<Long> warehouseIds, @Param("limit") int limit);

    /** 끝나지 않은 환불 요청의 상태별 건수, 아직 돌려주지 않은 금액, 기한이 지난 건수 */
    List<Map<String, Object>> countOpenRefunds(@Param("today") LocalDate today);

    /** 문의 상태별 건수와 답변 기한이 지난 건수. 제목과 내용은 읽지 않는다 */
    List<Map<String, Object>> countInquiries(@Param("now") LocalDateTime now);

    /** 지금 효력 있는 역할 이름 (홈 "내 정보") */
    String roleNames(@Param("adminUserId") long adminUserId);
}
