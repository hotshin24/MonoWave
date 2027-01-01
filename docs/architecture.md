# 구성과 요청 흐름

MonoWave는 고객 앱과 관리자 앱이 하나의 Spring Boot 백엔드를 사용하는 구조입니다. 백엔드는 도메인별 패키지와 MyBatis 매퍼로 나뉘며, MySQL에 업무 상태·이력·후속 처리 대상을 저장합니다.

```mermaid
flowchart LR
  C[고객 브라우저] --> N[Next.js 고객 앱]
  A[관리자 브라우저] --> V[Vite 개발 서버]
  N -->|API · 미디어| B[Spring Boot]
  V -->|API · 미디어| B
  B --> S[업무 서비스]
  S --> M[MyBatis 매퍼]
  M --> D[(MySQL)]
  B --> F[로컬 미디어]
  S --> P[PG · 택배 · 알림 어댑터]
  J[배치] --> S
```

그림의 관리자 프록시는 개발 환경 기준입니다. 관리자 운영 빌드는 별도 정적 파일 제공·프록시 구성이 필요합니다. 루트 [compose.yaml](../compose.yaml)은 MySQL을 실행하며 앱 전체를 배포하지 않습니다.

## 브라우저에서 DB까지

[고객 Next.js 설정](../frontend/customer/next.config.ts)과 [관리자 Vite 설정](../frontend/admin/vite.config.ts)은 `/api`·`/media`를 백엔드로 전달합니다. 기본 백엔드 주소는 `http://localhost:8089`이며 `BACKEND_URL`로 바꿀 수 있습니다.

컨트롤러는 요청을 서비스로 넘깁니다. 서비스가 인증 주체·업무 상태·금액을 확인하고 필요한 트랜잭션을 엽니다. MyBatis XML에는 조회·행 잠금·조건부 갱신 SQL을 두고, DB 제약으로 중복과 잘못된 상태를 함께 방어합니다.

고객은 액세스 토큰과 리프레시 처리를 사용합니다. 관리자는 DB 세션과 CSRF 보호를 사용하며 별도 권한·담당 범위 검사를 거칩니다. 관련 설정은 [SecurityConfig](../backend/src/main/java/com/shop/common/security/SecurityConfig.java)와 [AdminSecurityConfig](../backend/src/main/java/com/shop/admin/web/AdminSecurityConfig.java)에 있습니다.

## 업무 상태와 외부 호출

주문 생성은 당시 상품·가격·적용 조건을 주문에 복사하고 재고를 예약합니다. 결제 승인은 DB 상태 선점, 외부 PG 호출, 결과 반영으로 나눕니다. 결과 불명이나 늦은 응답은 조회·웹훅과 상태 판정을 통해 처리합니다. 자세한 경계는 [트랜잭션 문서](transactions.md)에 있습니다.

정기 작업은 백엔드 배치와 DB 프로시저·이벤트로 나뉩니다. 외부 업체 호출과 DB 커밋을 하나의 원자적 작업으로 만들 수 없으므로, 재조회·재처리·예외 검토 상태를 따로 둡니다. 모든 외부 작업의 정확히 한 번 실행을 보장하는 구조는 아닙니다.

## 주요 경로

| 경로 | 역할 |
| --- | --- |
| `backend/src/main/java/com/shop/` | 회원·상품·주문·결제·재고·배송·클레임·조달·정산 등 업무와 공통 기능 |
| `backend/src/main/resources/mapper/` | MyBatis SQL |
| `db/migration/` | Flyway 스키마 변경·공개용 기준 데이터 |
| `db/callback/`, `db/accounts/job_grants.tsv` | 마이그레이션 후 앱 계정·작업 계정의 권한 구성 |
| `frontend/shared/`, `frontend/tokens.css` | 두 앱의 공용 코드·스타일 |
| `frontend/scripts/sync-tokens.mjs` | 공용 원본과 앱별 사본 대조 |
| `infra/pdf-render/` | 문의 증빙 PDF를 이미지로 바꾸는 격리 실행 환경 |

기본 로컬 실행은 서버가 Flyway 마이그레이션도 수행합니다. [DbMigrate](../backend/src/main/java/com/shop/DbMigrate.java)는 마이그레이션만 실행하는 별도 진입점입니다. 구조 변경용 소유 계정과 앱 계정을 나누며 작업·조회 계정을 위한 구성도 둡니다.

## 선택 기능과 환경

[application.yml](../backend/src/main/resources/application.yml)의 `shop` 설정과 앱의 기능 플래그가 노출 범위를 결정합니다. AI 모델 연결은 기본 `OFF`입니다. 화면 스위치만 켜도 서버 기능이 열리는 것은 아닙니다.

기본 외부 연동은 가짜 업체·데모 구현입니다. [FakeVendorGuard](../backend/src/main/java/com/shop/common/env/FakeVendorGuard.java)는 실행 환경과 가짜 업체 설정의 조합을 검사합니다. PDF 변환 서버 주소가 없으면 해당 증빙 PDF 접수가 제한됩니다.
