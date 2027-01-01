# 데이터베이스 개요

MySQL과 Flyway를 사용합니다. 상세 칼럼·키·제약·인덱스의 기준은 `db/migration/` SQL입니다. 아래는 테이블 묶음과 구현 원칙의 개요이며 상세 설계서나 ERD를 대신하지 않습니다.

| 접두어 | 역할 |
| --- | --- |
| `SYS_` | 공통코드, 관리자·권한·세션, 감사·알림·배치·AI 실행 기록·매출/회원 집계 |
| `MBR_` | 회원·동의·배송지·등급 |
| `PRD_` | 상품·SKU·분류·가격·미디어·검수 |
| `ORD_` | 주문·상품 사본·금액·상태·처리 이력 |
| `PAY_` | 결제·웹훅·환불·적립금 등 |
| `INV_` | 현재고·확보·수불 원장·실사·예외 |
| `DLV_` | 출고 요청·출고·운송장·배송·회수 |
| `CLM_` | 문의·반품·보상 등 고객 요청 |
| `PRM_` | 할인·쿠폰·전시·콘텐츠·상품평 등 |
| `SCM_` | 창고·조달·협력사·재고 이동·정산 등 공급 업무 |

```mermaid
flowchart LR
  M[회원] --> O[주문과 주문 상품]
  P[상품과 SKU] --> O
  O --> Y[결제와 환불]
  O --> I[재고 확보]
  I --> S[현재고와 수불 원장]
  O --> D[출고와 배송]
  O --> C[고객 요청]
```

그림은 업무 연결을 요약한 것이며 실제 FK와 카디널리티를 표시한 ERD가 아닙니다.

## 마이그레이션과 권한

[build.gradle.kts](../backend/build.gradle.kts)가 마이그레이션·콜백·계정 권한 자원을 클래스 경로에 넣습니다. 기본 로컬 실행은 서버의 Flyway가 V 파일을 적용합니다. 마이그레이션만 수행하려면 환경 변수를 준비한 뒤 실행합니다.

```bash
cd backend
bash ./gradlew dbMigrate
```

실행 진입점은 [DbMigrate](../backend/src/main/java/com/shop/DbMigrate.java)입니다. 구조 변경용 소유 계정과 앱 계정을 나누고, 작업 계정의 권한은 [job_grants.tsv](../db/accounts/job_grants.tsv)를 사용합니다. 실제 비밀번호는 환경 변수로 전달합니다.

DB 서버 설정은 [my.cnf](../db/conf/my.cnf), 로컬 초기화는 `db/init/`과 [compose.yaml](../compose.yaml)을 확인합니다. 새 환경은 빈 DB에 전체 마이그레이션을 적용해 검증합니다. 이미 적용한 DB의 변경은 Flyway 이력과 일치해야 합니다.

## 데이터 처리 원칙

주문에는 당시 상품명·가격·적용 조건을 복사합니다. 상품 정보가 나중에 바뀌어도 과거 주문을 현재 값만으로 다시 계산하지 않기 위한 구조입니다. 현재 상태와 변경 이력을 나누고, 재고는 현재고와 확보·수불 원장을 함께 기록합니다.

PK·FK·유일 제약·CHECK와 서비스 검사를 함께 사용합니다. 요청 키·이벤트 키의 중복은 유일 제약으로, 수량과 상태 전환은 조건부 갱신·행 잠금으로 제어합니다. 외부 PG와 DB 커밋은 분리되어 결과 불명·후속 조회 자료도 둡니다. 연결 기본 격리 수준은 `READ COMMITTED`입니다.

개인정보에는 암호화·가림·접근 기록을 적용하는 공통 기능이 연결됩니다. 키와 실제 운영 데이터는 저장소에 두지 않습니다. 공개용 기준 데이터와 데모 자료는 실제 운영 자료가 아니며, 내부 상세 정책·설계 자료는 이 개요에 포함하지 않습니다.

## 확인할 시험

[MigrationTest](../backend/src/test/java/com/shop/common/MigrationTest.java)는 마이그레이션 적용·DB 구조·기준 데이터·연결 설정을 확인합니다. [PolicyKeyCoverageTest](../backend/src/test/java/com/shop/common/PolicyKeyCoverageTest.java)는 정책 키 시험 자원과 코드의 대응을 확인합니다. 실행 명령과 결과 경로는 [testing.md](testing.md)를 봅니다.
