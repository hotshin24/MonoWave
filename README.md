# MonoWave

**한 사람이 기획·개발한 패션 온라인몰 포트폴리오**입니다. 고객의 상품 탐색·주문과 관리자의 상품 검수·재고·출고·환불 업무를 하나의 데이터 흐름으로 연결했습니다.

[라이브 화면](https://monowavestudio.com)은 구경만 가능합니다. 실제 상품 판매나 주문 이행을 위한 서비스가 아닙니다.

규모: 백엔드 JUnit 시험 메서드 **3,572개** · DB 마이그레이션 **270개** · 원본 이력 **6,919개 + 공개용 정리 커밋 1개**(총 6,920커밋).

시험 수는 코드에 선언한 메서드 수이며, 매개변수·반복 실행 사례 수나 통과 수가 아닙니다.

## 무엇을 볼 수 있나요?

| 고객 화면 | 관리자 화면 |
| --- | --- |
| 상품 목록·상세·검색, 장바구니, 회원·배송지 | 상품 등록·검수·가격 결재, 회원·역할·권한 |
| 주문서·결제 결과·주문 조회·반품 신청 | 주문·결제·환불, 재고·창고 이동·출고·회수 |
| 쿠폰·적립금·찜·상품평·문의 | 조달·협력사 지급·정산, 통계·알림·배치·감사 기록 |

기능별 스위치에 따라 화면과 API가 열립니다. AI 도우미는 선택 기능이며 모델 연결은 기본 `OFF`입니다.

## 설계에서 중점 둔 부분

- **주문과 재고:** 주문 생성과 재고 예약을 같은 트랜잭션에서 처리하고, 품절이면 함께 되돌립니다.
- **결제의 경계:** 승인 선점 → 트랜잭션 밖 PG 호출 → 결과 반영으로 나눕니다. 결과 불명은 조회·웹훅으로 이어받습니다.
- **동시 요청:** 행 잠금·조건부 갱신·유일 제약을 함께 사용하고, 잠금 충돌은 정해진 경계에서 다시 시도합니다.
- **관리 업무:** 고객 인증과 관리자 세션·권한을 나누고, 업무 처리와 변경 기록을 연결합니다.

## 기술 스택

| 영역 | 빌드 파일의 선언 |
| --- | --- |
| 백엔드 | Java 25 · Spring Boot 4.2.0 · MyBatis Starter 4.1.0 · Gradle 9.9.3 |
| 데이터 | MySQL 8.4 · Flyway |
| 고객 앱 | Next.js 16.5.1 · React 19.3.1 · TypeScript `^5` |
| 관리자 앱 | Vite `^8.4.0` · React `^19.3.1` · TypeScript `~7.0.2` |
| 시험 | JUnit Platform · Testcontainers · Playwright `^1.66.1` |

`^`·`~`는 버전 범위입니다. npm의 정확한 설치 판은 각 앱의 `package-lock.json`을 따릅니다.

## 코드 길잡이 10곳

| 코드 | 읽을 내용 |
| --- | --- |
| [OrderCreateService](backend/src/main/java/com/shop/order/service/OrderCreateService.java) | 요청 키·금액 확인과 주문 생성 |
| [StockCommitmentService](backend/src/main/java/com/shop/inventory/service/StockCommitmentService.java) | 재고 예약·할당·해제 |
| [StockMapper.xml](backend/src/main/resources/mapper/inventory/StockMapper.xml) | 행 잠금과 조건부 수량 갱신 SQL |
| [PaymentService](backend/src/main/java/com/shop/payment/service/PaymentService.java) | PG 호출 전후의 트랜잭션 분리 |
| [LockConflictRetry](backend/src/main/java/com/shop/common/persistence/LockConflictRetry.java) | 잠금 충돌 재시도 경계 |
| [PgWebhookService](backend/src/main/java/com/shop/payment/service/PgWebhookService.java) | 결제 웹훅 수신·처리 |
| [AdminSecurityConfig](backend/src/main/java/com/shop/admin/web/AdminSecurityConfig.java) | 관리자 세션·CSRF·접근 설정 |
| [CheckoutPage](frontend/customer/src/components/checkout/CheckoutPage.tsx) | 고객 주문서와 결제 연결 |
| [관리자 api.ts](frontend/admin/src/lib/api.ts) | 공통 API 요청·오류 처리 |
| [MigrationTest](backend/src/test/java/com/shop/common/MigrationTest.java) | 실제 MySQL의 마이그레이션·제약 확인 |

## 구조와 실행

```text
backend/           API · 업무 서비스 · SQL 매퍼 · 시험
frontend/customer/ Next.js 고객 앱
frontend/admin/    Vite 관리자 앱
frontend/e2e/      Playwright 화면 시험
frontend/shared/   두 앱의 공용 코드
db/                마이그레이션 · 기준 데이터 · DB 설정
infra/             PDF 변환 등 부가 실행 환경
scripts/           변경 범위별 시험 계획 도구
```

JDK 25, Node.js 24 계열·npm, Docker Compose를 준비합니다. 루트에서 `.env.example`을 `.env`로 복사하고 DB 비밀번호와 필수 키를 설정합니다. [환경·데모 자료 준비와 시험 안내](docs/testing.md)에 전체 순서가 있습니다.

```bash
# 저장소 루트: .env 설정 뒤
set -a
source .env
set +a
export SHOP_ADMIN_COOKIE_SECURE=false SHOP_MEMBER_COOKIE_SECURE=false
docker compose up -d
(cd backend && bash ./gradlew bootRun --args='--server.port=8089')
```

별도 터미널에서 각 앱을 실행합니다.

```bash
npm ci --prefix frontend/customer
SITE_URL=http://localhost:3000 npm run dev --prefix frontend/customer -- --port 3000
```

```bash
npm ci --prefix frontend/admin
npm run dev --prefix frontend/admin
```

고객은 `http://localhost:3000`, 관리자는 `http://localhost:5173`입니다. 백엔드 시험은 `(cd backend && bash ./gradlew test)`로 실행합니다.

## 문서·이력·한계

[구성과 요청 흐름](docs/architecture.md) · [재고·결제 트랜잭션](docs/transactions.md) · [시험과 실행](docs/testing.md) · [DB 개요](docs/database.md) · [개발 이력 안내](docs/development-history.md)

공개 이력에서는 내부 문서와 일부 설정값을 걷어 냈습니다. 이 때문에 원본과 커밋 해시가 다르며, 내부 문서만 바꾼 커밋은 변경 내용 없이 메시지만 남아 있습니다.

PG·택배·알림·본인 인증은 기본적으로 가짜 어댑터를, 소셜 로그인은 데모 구현을 사용합니다. Toss 테스트 어댑터 코드는 실제 결제 계약·운영 검증을 뜻하지 않습니다. 상품 사진·생성 이미지와 내부 상세 설계는 포함하지 않아 라이브 화면과 다를 수 있습니다. AI·정산 등 선택 기능의 코드가 있다는 사실이 실제 업무 적용 완료를 뜻하지 않습니다.

**포트폴리오 열람용입니다. 별도 허락 없는 무단 재사용·복제·배포를 금지합니다.** 제삼자 구성 요소에는 각 구성 요소의 이용 조건이 적용됩니다.
