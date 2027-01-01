# 로컬 실행과 시험

## 준비와 환경 변수

JDK 25, Node.js 24 계열·npm, Docker Compose가 필요합니다. 백엔드는 Gradle Wrapper를 사용합니다. Node.js 계열은 화면 시험 CI의 설정을 기준으로 합니다.

저장소 루트에서 설정 파일을 준비합니다.

```bash
cp .env.example .env
openssl rand -base64 32
```

DB 비밀번호 예시를 바꾸고 아래 키마다 서로 다른 생성값을 넣습니다.

- `SHOP_CRYPTO_ENC_KEY_1`
- `SHOP_CRYPTO_HMAC_KEY_1`
- `SHOP_CRYPTO_CI_HMAC_KEY`
- `SHOP_JWT_MEMBER_KEY`

협력사 계좌 승인·지급 흐름에는 `SHOP_CRYPTO_PROOF_KEY_1`도 별도로 생성해 설정합니다. 로컬에서는 `SHOP_ENVIRONMENT=local`, AI는 `SHOP_AI_MODEL_MODE=OFF`를 사용합니다. 저장된 자료가 있는 상태에서 암호화 키를 임의로 바꾸면 기존 자료를 읽지 못할 수 있습니다.

새 터미널마다 루트에서 자신의 `.env`를 환경 변수로 내보냅니다. Compose가 읽는 `.env`와 백엔드 프로세스의 환경 변수는 구분됩니다. `source`는 셸 코드로 실행되므로 값의 공백·특수 문자를 올바르게 인용합니다.

```bash
set -a
source .env
set +a
```

HTTP 로컬 로그인에는 실행 전에 다음 값을 내보냅니다. 실제 배포에서는 Secure 쿠키 설정을 유지합니다.

```bash
export SHOP_ADMIN_COOKIE_SECURE=false
export SHOP_MEMBER_COOKIE_SECURE=false
```

## DB와 백엔드

루트에서 MySQL을 시작하고 healthy 상태를 확인합니다.

```bash
docker compose up -d
docker compose ps
```

환경을 내보낸 터미널에서 서버를 시작합니다. Flyway가 마이그레이션을 적용합니다.

```bash
cd backend
bash ./gradlew bootRun --args='--server.port=8089'
```

[compose.yaml](../compose.yaml)은 DB만 실행합니다. 구조 변경 계정과 앱 계정·작업 계정의 구성은 [DB 개요](database.md)를 참고합니다.

## 빈 로컬 DB에 데모 자료 넣기

기준 데이터만 적용한 빈 로컬 DB에서 별도 터미널로 실행합니다. 먼저 루트의 `.env`를 내보냅니다. 사진 대신 대체 이미지를 쓰는 옵션을 사용합니다.

```bash
cd backend
SHOP_DEMO_IMAGE_PLACEHOLDER=true bash ./gradlew demoSeed
bash ./gradlew demoOrders
bash ./gradlew demoProducts
```

순서를 지키고 같은 DB에 반복 실행하지 않습니다. `demoSeed`는 상품·회원 자료를 확인해 빈 DB가 아니면 중단합니다. 데모 계정 안내는 실행 출력과 [DemoSeed.java](../backend/src/test/java/com/shop/demo/DemoSeed.java)에서 확인할 수 있습니다.

## 고객·관리자 앱

서로 다른 터미널에서 루트를 기준으로 실행합니다.

```bash
npm ci --prefix frontend/customer
SITE_URL=http://localhost:3000 npm run dev --prefix frontend/customer -- --port 3000
```

```bash
npm ci --prefix frontend/admin
npm run dev --prefix frontend/admin
```

고객 앱은 `http://localhost:3000`, 관리자 앱은 `http://localhost:5173`입니다. 두 앱은 기본 `http://localhost:8089`로 API·미디어 요청을 전달합니다. 바꾸려면 앱 실행 전에 `BACKEND_URL`을 설정합니다.

## 백엔드 시험

JUnit 기반 규칙 시험, Spring 통합 시험, Testcontainers의 MySQL을 사용하는 마이그레이션·제약·업무 흐름 시험이 있습니다. 전체 시험에는 Docker가 필요합니다. 시험 설정은 `backend/src/test/resources/config/application.yml`, 컨테이너 구성은 [TestcontainersConfiguration](../backend/src/test/java/com/shop/TestcontainersConfiguration.java)에 있습니다.

루트에서:

```bash
cd backend
bash ./gradlew test --tests com.shop.common.LockConflictRetryTest
bash ./gradlew test --tests com.shop.common.MigrationTest
bash ./gradlew test --tests com.shop.order.OrderCreateTest --tests com.shop.inventory.StockCommitmentTest --tests com.shop.payment.PaymentTest
bash ./gradlew test
```

| 시험 | 확인하는 범위 |
| --- | --- |
| [MigrationTest](../backend/src/test/java/com/shop/common/MigrationTest.java) | V 파일 적용·남은 마이그레이션·제약·기준 데이터·연결 설정 |
| [OrderCreateTest](../backend/src/test/java/com/shop/order/OrderCreateTest.java) | 주문 생성과 요청 키·금액·상태 검사 |
| [StockCommitmentTest](../backend/src/test/java/com/shop/inventory/StockCommitmentTest.java) | 재고 예약·할당·해제 |
| [PaymentTest](../backend/src/test/java/com/shop/payment/PaymentTest.java) | 결제 시작·승인·결과 반영 |
| [LockConflictRetryTest](../backend/src/test/java/com/shop/common/LockConflictRetryTest.java) | 잠금 충돌 재시도 경계 |

결과는 `backend/build/test-results/test/`, HTML 보고서는 `backend/build/reports/tests/test/`에 생성됩니다. 시험 개수나 성공률은 실행 결과로 판단합니다.

## Playwright 화면 시험

Bash·curl·lsof와 Docker가 필요합니다. 고객 PC·모바일과 관리자 화면을 Chromium·Firefox·WebKit 프로젝트로 나눕니다. 접근성 검사에는 axe-core를 사용합니다.

루트에서 준비합니다.

```bash
npm ci --prefix frontend/customer
npm ci --prefix frontend/admin
npm ci --prefix frontend/e2e
cd frontend/e2e
npx playwright install --with-deps
node scripts/preflight.mjs
npm run e2e
```

`npm run e2e`는 [run.sh](../frontend/e2e/scripts/run.sh)로 시험 DB·백엔드·데모 자료를 준비하고 Playwright를 실행한 뒤 정리합니다. 앱은 [playwright.config.ts](../frontend/e2e/playwright.config.ts)의 `webServer`가 운영 빌드로 띄웁니다. `npm test`는 Playwright만 실행하므로 서버 준비가 별도로 필요합니다.

시험 컨테이너·포트·미디어 경로는 [env.sh](../frontend/e2e/scripts/env.sh)에 있습니다. 준비 스크립트가 같은 시험 컨테이너와 지정 미디어 폴더를 정리하므로 다른 작업의 이름·경로로 바꾸지 않습니다. 기능 플래그와 추가 시험 자료에 따라 건너뛰는 사례가 달라질 수 있습니다.

고객 Chromium만 실행하는 예:

```bash
npm run e2e -- --project=customer-pc-chromium --project=customer-mobile-chromium
```

CI의 HTML 보고서는 `frontend/e2e/playwright-report/`, 로컬 보고서는 기본적으로 임시 디렉터리 아래에 생성됩니다. 로컬에서 프로젝트 폴더에 보고서를 남기고 열려면:

```bash
E2E_OUTPUT_DIR="$PWD" npm run e2e
npm run report -- ./report
```

PDF 증빙 사례에는 [PDF 변환 구성](../infra/pdf-render/compose.yaml)과 `SHOP_INQUIRY_PDF_RENDERER_URL` 설정이 추가로 필요합니다. 기본 화면 시험 실행만으로 모든 선택 기능을 확인하는 것은 아닙니다.

## 빌드·린트·타입 검사

루트에서 실행합니다.

```bash
npm run lint --prefix frontend/customer
npm run lint --prefix frontend/admin
npm run typecheck --prefix frontend/e2e
npm run build --prefix frontend/admin
SITE_ENV=test SITE_URL=http://localhost:3000 npm run build --prefix frontend/customer
(cd backend && bash ./gradlew bootJar)
```

고객 운영 배포 빌드는 `SITE_ENV=test` 없이 실제 HTTPS `SITE_URL`을 설정합니다. Next.js 설정이 Git의 HEAD를 읽으므로 Git 체크아웃에서 빌드합니다. 두 앱의 `predev`·`prebuild`는 [sync-tokens.mjs](../frontend/scripts/sync-tokens.mjs)로 공용 코드·스타일 사본을 대조합니다. 불일치가 나면 원본과 사본의 변경을 확인해야 합니다.

## CI 사용 범위

[db-test.yml](../.github/workflows/db-test.yml)은 수동 DB 시험용이고, [e2e.yml](../.github/workflows/e2e.yml)은 main의 코드 변경 또는 수동 실행으로 화면 시험을 실행합니다.

DB 워크플로는 제공된 DB 시험을 실행하며, 별도 DDL 검증기를 호출하는 입력과 작업은 포함하지 않습니다. 화면 CI의 설계 검토 기능은 `backend/src/test/resources/design-review/public-example`의 명시적인 합성 예시를 읽습니다. 이 자료는 실제 DB·설계 검증 결과가 아닙니다. 로컬 기본 실행과 CI의 선택 기능·자료 범위를 구분해야 합니다.

빌드·업무 시험·화면 시험은 서로 다른 검증입니다. 워크플로 존재나 과거 커밋 메시지의 시험 언급만으로 현재 코드의 성공을 판단하지 않습니다.

## 이 맥에서 확인한 외부 서비스 의존 시험

이 맥에서 DB 시험을 실행한 결과, 문서 변환 서비스(`infra/pdf-render`)와 알림 업체 설정을 준비해야 통과하는 시험이 다음 36개 있었다. 같은 환경에서 원본을 실행했을 때도 같은 36개 결과를 확인했다. 아래 수는 이 환경에서 확인한 실행 기록이다.

| 시험 클래스 | 해당 시험 수 |
| --- | ---: |
| WishlistAndAlertTest | 30 |
| PickupFlowTest | 4 |
| SupplyMonthTest | 1 |
| SupplyStockTest | 1 |
| 합계 | 36 |

PDF 변환 구성은 [infra/pdf-render/compose.yaml](../infra/pdf-render/compose.yaml)에 있다. 저장소 루트에서 서비스 구성을 빌드하고 시작한다.

```bash
docker compose -f infra/pdf-render/compose.yaml up -d --build
```

백엔드가 실제로 접속할 수 있는 변환 서비스의 HTTP 주소를 `SHOP_INQUIRY_PDF_RENDERER_URL`에 설정한다. 빈 값이면 PDF를 받지 않는다. 기본 Compose는 리눅스의 같은 컴퓨터를 전제로 한 내부망 구성이고 호스트 포트를 공개하지 않는다. macOS의 Docker 환경에서는 이 명령만으로 `localhost:8080`에 연결된다고 가정하지 말고, 백엔드와 변환 서비스의 연결 경로를 먼저 준비해야 한다.

알림 시험은 실제 업체 대신 `FakeNotificationVendorClient`를 사용한다. [application.yml](../backend/src/main/resources/application.yml)에서 확인할 값은 다음과 같다.

```yaml
shop:
  notification:
    vendor:
      client: fake
    message-vendor-cd: DEMO_MESSAGE
    email-vendor-cd: DEMO_EMAIL
```

시험 DB의 업체·채널·템플릿 설정도 이 코드와 일치해야 한다. [WishlistAndAlertTest](../backend/src/test/java/com/shop/member/productalert/WishlistAndAlertTest.java)는 가짜 업체 빈이 하나인지, 위 설정이 맞는지, 실제 업체 주소·키 설정 이름이 공급되지 않았는지를 실행 전에 확인한다. 이 시험에 실제 업체 접속 설정을 넣지 않는다. [NotificationTestSupport](../backend/src/test/java/com/shop/notification/NotificationTestSupport.java)는 시험용 연락처로 발송·결과 조회를 수행해 계약 서면 교부 등을 준비한다. 별도 공유 DB 대신 각 시험이 소유한 Testcontainers DB를 사용하는 조건도 유지한다.
