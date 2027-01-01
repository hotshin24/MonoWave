# 재고 확보와 결제 승인

일반 회원 주문과 동기 결제 승인 경로를 설명합니다. 잠금 순서는 진입 경로마다 다르며, 아래 표가 모든 업무의 단일 잠금 규칙은 아닙니다.

## 주문 생성과 재고 확보

[OrderCreateService.create](../backend/src/main/java/com/shop/order/service/OrderCreateService.java)는 트랜잭션 안에서 회원을 잠그고 요청 키를 확인합니다. 판매 조건·구매 가능 여부와 할인·쿠폰·적립금, 화면에 제시된 금액을 서버 계산과 대조한 뒤 주문·상품 사본·상태 이력을 저장합니다. 일반 상품 재고와 사은품을 예약하며, 확보 실패는 같은 트랜잭션을 되돌립니다.

[StockCommitmentService](../backend/src/main/java/com/shop/inventory/service/StockCommitmentService.java)는 호출자의 트랜잭션 안에서 실행하도록 `MANDATORY`를 사용합니다. 후보 현재고를 ID 오름차순으로 잠그고 수량을 확인합니다. 출고 센터를 우선하되 한 주문 줄의 수량을 채울 수 있는 재고 행을 고릅니다. 갱신 SQL에도 수량 조건을 걸고 확보 행을 남깁니다.

결제 전에는 예약, 결제 완료 반영에서는 할당으로 전환합니다. 실제 출고 차감은 별도 [StockShipmentService](../backend/src/main/java/com/shop/inventory/service/StockShipmentService.java)가 처리합니다.

```mermaid
sequenceDiagram
  participant C as 고객
  participant O as 주문 서비스
  participant D as MySQL
  C->>O: 주문 내용 + Idempotency-Key
  O->>D: 트랜잭션 시작 · 회원 잠금
  O->>D: 키 · 판매 조건 · 금액 확인
  O->>D: 주문 사본 · 할인 예약 · 이력 저장
  O->>D: 현재고 ID 순 잠금 · 조건부 예약
  alt 확보 성공
    O->>D: 커밋
    O-->>C: 주문번호
  else 확보 또는 검증 실패
    O->>D: 롤백
    O-->>C: 오류
  end
```

## 승인 선점과 결과 반영

[PaymentService.confirm](../backend/src/main/java/com/shop/payment/service/PaymentService.java)은 승인 선점 트랜잭션과 결과 반영 트랜잭션 사이에서 PG를 호출합니다.

```mermaid
sequenceDiagram
  participant C as 고객
  participant P as 결제 서비스
  participant D as MySQL
  participant G as PG 어댑터
  C->>P: 승인 요청
  P->>D: 선점 트랜잭션 · 상태와 금액 확인
  D-->>P: 커밋
  P->>G: 트랜잭션 밖 승인 호출
  G-->>P: 승인 · 거절 · 결과 불명
  P->>D: 반영 트랜잭션 · 다시 잠금 · 결과 적용
  D-->>P: 커밋
  P-->>C: 현재 결제 상태
```

선점 단계는 주문·결제 상태와 금액·기한을 검사하고 승인 요청을 조건부 갱신합니다. 이미 처리 중이거나 끝난 요청은 현재 상태를 반환합니다. 반영 단계는 행을 다시 잠그고 응답을 적용합니다.

결과를 확정할 수 없으면 `UNKNOWN`으로 남겨 후속 조회가 이어받습니다. 승인 뒤 DB 반영에 실패해도 PG 승인을 무조건 다시 보내지 않습니다. [PaymentBatchService](../backend/src/main/java/com/shop/payment/service/PaymentBatchService.java)와 [PgWebhookService](../backend/src/main/java/com/shop/payment/service/PgWebhookService.java)가 후속 결과를 처리합니다. 늦은 승인·취소 응답은 현재 상태와 대조해 판정합니다.

## 주요 잠금 순서

| 경로 | 주요 순서 |
| --- | --- |
| 주문 생성 | 회원 → 혜택·한도·쿠폰 처리 → 주문·상품 저장 → 일반 상품 현재고 → 사은품 |
| 일반 재고 확보·해제 | 현재고 ID 오름차순 → 확보 상태 변경·이력 |
| 승인 선점 | 실패 제한용 잠금 → 주문 → 주문의 결제 행 → 결제 처리 정보 |
| 승인 결과 반영 | 주문 → 결제 행 → 결제 처리 정보 → 주문 완료·재고 할당 등 후속 처리 |

결제 완료 후에는 회원·적립금·쿠폰 등 추가 행도 잠급니다. [OrderPaymentSupport](../backend/src/main/java/com/shop/order/service/OrderPaymentSupport.java)와 [StockMapper.xml](../backend/src/main/resources/mapper/inventory/StockMapper.xml)을 함께 읽어야 합니다. 연결 기본 격리 수준은 `READ COMMITTED`이고, 행 잠금·조건부 갱신·DB 제약을 함께 사용합니다.

## 멱등 키의 범위

주문 생성은 `Idempotency-Key`와 회원·요청 내용 요약값을 대조합니다. 같은 회원과 같은 요약이면 기존 주문을 반환하고, 다른 내용이나 다른 회원의 키 재사용은 거절합니다. DB 유일 제약도 중복 생성을 막습니다.

현재 `contentHash`는 배송지·연락처를 포함하지 않고 적립금 요청값 전체를 반영하지도 않습니다. 키가 모든 입력의 동일성을 보증하지 않으므로 배송지 등 주문 내용을 고치면 새 키를 사용해야 합니다.

결제 시작에도 요청 키가 있습니다. 승인 단계는 결제 상태와 승인 요청 시각으로 중복 호출을 제어합니다. 재고 해제·전환은 이벤트 키와 유일 제약을 사용하며, API마다 같은 키 규칙을 쓰는 것은 아닙니다.

## 잠금 충돌 재시도

[LockConflictRetry](../backend/src/main/java/com/shop/common/persistence/LockConflictRetry.java)는 Spring이 잠금 충돌로 분류한 예외만 제한적으로 다시 실행합니다. 주문 생성은 새 트랜잭션으로 전체를 다시 실행하고, 결제 승인 반영은 같은 PG 결과로 반영 단계만 다시 실행합니다. 이미 호출자 트랜잭션이 있으면 다시 시도하지 않습니다.

품절·검증 실패·일반 외부 오류를 이 재시도로 감추지 않습니다. 최종 실패 시 오류를 반환하며 클라이언트는 현재 상태와 키의 범위를 확인해야 합니다. 관련 시험은 [testing.md](testing.md)를 봅니다.
