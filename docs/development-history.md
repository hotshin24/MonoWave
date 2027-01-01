# 개발 이력 안내

MonoWave는 데이터와 공통 기반에서 시작해 고객 주문 흐름, 관리자 업무, 화면·외부 응답의 안정화로 확장했습니다. 아래는 현재 코드에서 각 개발 단계의 결과를 찾는 길잡이입니다.

| 단계 | 구현한 내용 | 대표 코드 |
| --- | --- | --- |
| 데이터·공통 기반 | 스키마 변경, 인증·행위자·공통 오류와 데이터 접근 기반 | [마이그레이션 진입점](../backend/src/main/java/com/shop/DbMigrate.java), [인증 설정](../backend/src/main/java/com/shop/common/security/SecurityConfig.java) |
| 고객 주문 흐름 | 상품 확인·금액 계산·주문 생성·재고 확보·결제 승인 | [주문 생성](../backend/src/main/java/com/shop/order/service/OrderCreateService.java), [결제](../backend/src/main/java/com/shop/payment/service/PaymentService.java) |
| 출고와 후속 처리 | 재고 할당·출고 차감, 결제 조회·웹훅·환불 연결 | [출고 재고](../backend/src/main/java/com/shop/inventory/service/StockShipmentService.java), [결제 배치](../backend/src/main/java/com/shop/payment/service/PaymentBatchService.java) |
| 관리자 업무 | 상품·가격·주문·재고·회원·조달·정산과 권한·감사 화면 | [관리자 앱](../frontend/admin/src/), [관리자 보안](../backend/src/main/java/com/shop/admin/web/AdminSecurityConfig.java) |
| 고객 화면 확장 | 반품·쿠폰·적립금·찜·문의 등 선택 기능 | [고객 앱](../frontend/customer/src/app/), [주문서](../frontend/customer/src/components/checkout/CheckoutPage.tsx) |
| 안정화와 선택 기능 | 잠금 충돌 재시도, 실제 DB·브라우저 시험, AI 도우미와 실행 기록 | [재시도](../backend/src/main/java/com/shop/common/persistence/LockConflictRetry.java), [화면 시험](../frontend/e2e/), [AI 코드](../backend/src/main/java/com/shop/ai/) |

## Git 이력 읽기

전체 이력과 특정 영역의 변경은 다음 명령으로 확인할 수 있습니다.

```bash
git log --reverse --date=short --format='%h %ad %s'
git log --date=short --format='%h %ad %s' -- backend frontend db
git log --follow -- backend/src/main/java/com/shop/payment/service/PaymentService.java
```

기능 도입, 수정, 시험 보완과 병합이 섞여 있습니다. 커밋 수는 기능 수나 개발 시간과 같지 않고, 메시지에 시험 결과가 있어도 현재 코드의 재검증을 대신하지 않습니다.

## 공개 이력의 차이

공개 이력에서는 내부 문서와 일부 설정값을 걷어 냈습니다. 이 정리로 원본과 커밋 해시가 다릅니다. 내부 문서만 바꾼 커밋은 변경 내용 없이 메시지만 남아 있습니다. 이런 커밋은 기능 추가의 증거가 아니라 개발 과정의 흐름으로 읽어야 합니다.

공개용 설명·실행 보완은 별도 변경으로 구분합니다. 실행과 시험은 [testing.md](testing.md)의 절차로 확인합니다.
