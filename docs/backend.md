# 백엔드 구조

Spring Boot 4, Java 21, MyBatis, PostgreSQL 17, Redis 7. 기능은 [features.md](features.md), 테이블은 [ERD.md](ERD.md), 서버 구성은 [README의 아키텍처](../README.md#아키텍처).

## 패키지 구성

도메인별로 나누고, 한 도메인 안에 컨트롤러·서비스·매퍼를 함께 둔다 (`backend/src/main/java/com/sihwan/market`).

| 패키지 | 맡은 일 |
| --- | --- |
| `auth` | 가입·로그인(JWT 발급), 이메일 인증·재설정 메일, 소셜 로그인(카카오·구글), 로그인 잠금 |
| `member` | 회원 조회·정지, 배송지·찜 |
| `seller` | 입점 신청·심사, 판매자 탈퇴 조건 |
| `product` | 상품·옵션·사진, 재고 선점(Redis), 상품 캐시, 관리자 숨기기 |
| `order` | 주문 생성·조회, 배송(발송·수령확인), 배송비, 주문 만료 배치 |
| `payment` | PortOne 결제 확인·웹훅, 결제 취소 재시도, 멈춘 건 알림 |
| `refund` | 환불, 반품·교환, 환불 복구 배치 |
| `settlement` | 일 정산, 정합성·누락 검사, 정산 확정, 정산 락 |
| `benefit` | 쿠폰, 적립금, 할인 계산 |
| `review`, `question`, `report`, `support` | 리뷰(사진), 상품 문의, 상품 신고, 공지·고객 문의 |
| `notification` | 앱 안 알림 |
| `config`, `common` | 보안 설정, 요청 제한, Redis 서킷 브레이커, 공통 에러 응답 |

## 요청이 처리되는 길

```mermaid
flowchart LR
    C[클라이언트] --> CD[Caddy<br/>HTTPS, 헤더]
    CD --> SF[Spring Security<br/>JWT 검증, 역할 검사]
    SF --> RL[요청 제한<br/>Redis]
    RL --> CT[Controller<br/>검증, 응답]
    CT --> SV[Service<br/>규칙, 트랜잭션]
    SV --> MP[MyBatis Mapper<br/>SQL]
    MP --> DB[(PostgreSQL)]
    SV --> RD[(Redis<br/>캐시, 선점, 락)]
    SV --> PO[PortOne]
```

- **인증**: 로그인하면 역할(role)과 토큰 버전(ver)이 든 JWT(1시간)를 준다. 매 요청마다 서명·만료와 함께 DB의 토큰 버전이 같은지, 탈퇴·정지 상태가 아닌지를 본다. 비밀번호 변경, 로그아웃, 정지, 탈퇴에서 버전이 오르거나 조회가 비어 이전 토큰이 모두 막힌다.
- **권한**: URL 패턴으로 나눈다 (`/api/admin/**` 관리자, `/api/seller/**` 판매자, 주문·쿠폰·배송지 구매자). 상품 쓰기는 판매자이고 소유자 확인은 서비스에서 한다.
- **요청 제한**: 주문은 사용자별, 로그인·가입·메일 발송은 IP별로 슬라이딩 윈도우(근사)로 센다. Redis가 죽으면 통과시킨다.
- **에러 형식**: `{status, code, message}` 한 가지. 검증 실패·권한·예상 못 한 오류 모두 `GlobalExceptionHandler`가 같은 모양으로 낸다.
- **SQL**: MyBatis 어노테이션 매퍼에 SQL을 직접 쓴다. 스키마 변경은 Flyway 마이그레이션(`V1`~`V28`)으로만 한다.

## 주문과 결제

```mermaid
sequenceDiagram
    participant U as 구매자
    participant A as 앱
    participant R as Redis
    participant D as PostgreSQL
    participant P as PortOne
    U->>A: 주문 생성
    A->>R: 선착순 상품 재고 선점 (Lua)
    A->>D: 트랜잭션: 재고 조건부 차감, 쿠폰·적립금 사용, 주문·항목 저장
    A-->>U: 주문 번호, 금액 (CREATED)
    U->>P: 결제창에서 결제
    U->>A: 결제 확인 요청 (또는 PortOne 웹훅)
    A->>P: 결제 조회 (트랜잭션 밖)
    A->>D: 트랜잭션: 결제 저장, 조건부 UPDATE로 PAID
    A-->>U: PAID
```

- **재고**: 한 문장짜리 조건부 UPDATE(`stock >= 수량`)가 최종 방어선이다. 상품 id 순으로 잠가 여러 상품을 서로 다른 순서로 주문해도 데드락이 나지 않는다. 선착순 상품은 그 앞에서 Redis로 걸러 DB 트랜잭션 수를 줄인다.
- **외부 호출**: PortOne 조회는 트랜잭션 밖에서 한다. DB 커넥션을 잡은 채 네트워크를 기다리지 않는다.
- **금액 대조**: 결제 금액·통화가 주문과 다르면 거절하고, 다른 주문의 결제 번호는 막는다. 같은 결제 번호를 다시 보내면 같은 결과를 돌려준다(멱등).
- **웹훅과 확인 요청이 겹쳐도** 결제는 고유 키로 한 번만 저장된다.
- **늦은 결제**: 이미 만료·취소된 주문에 돈이 들어오면 `CANCEL_REQUESTED`로 기록하고 전액 취소를 요청한다. 실패하면 배치가 다시 시도한다.
- **만료**: 배치가 오래된 `CREATED` 주문을 취소하고 재고·쿠폰·적립금을 되돌린다. 선착순 상품은 일반(30분)보다 짧다(10분).

## 환불과 반품

- 환불은 항목 단위다. 실패하지 않은 환불은 항목당 하나만 허용하는 부분 유니크 인덱스와 주문 행 잠금으로 이중 환불을 막는다.
- PortOne에 취소를 요청하고 응답을 못 받은 환불은 `REQUESTED`로 남는다. 복구 배치가 PortOne의 누적 취소액과 DB의 완료 합계를 비교해 완료 또는 실패로 정리한다.
- 반품·교환은 신청 → 판매자 회수 확인 → 환불(또는 재발송) 순서다. 쓴 적립금은 돌려주고 쿠폰은 돌려주지 않는다. 수령확인으로 쌓은 적립금은 회수한다.

## 정산

```mermaid
flowchart LR
    T[매일 01:00 또는 관리자 실행] --> LK[날짜별 락<br/>Redis]
    LK --> Q[전일 결제 매출·환불 일괄 조회]
    Q --> G["판매자별 계산<br/>수수료 = floor((매출 - 환불 - 배송비) × 수수료율)"]
    G --> I[정산 행 + 명세 insert<br/>ON CONFLICT DO NOTHING]
    I --> CH[정합성·누락 검사]
    CH --> N[결과 알림, 웹훅]
    I --> AP[관리자 확정]
```

- **멱등**: `(판매자, 날짜)` 유니크와 `ON CONFLICT DO NOTHING`, 명세의 원천 건 유니크 덕에 같은 날을 다시 돌려도 중복이 없다.
- **고정**: 수수료율은 정산 행에 그 시점 값을 저장한다. 환불은 환불한 날의 정산에서 음수로 차감해 이미 끝난 정산을 고치지 않는다.
- **검증**: 정산 행의 합계가 원천(결제·환불·명세)과 맞는지 다시 계산하는 쿼리가 있다. 금액 변조, 명세 삭제, 정산 뒤 환불 삽입을 찾아낸다. 정산 행이 통째로 빠진 날도 검사한다.
- **락**: 같은 날짜가 동시에 두 번 돌지 않게 Redis 락을 잡고, 판매자 한 명을 처리할 때마다 만료 시간을 늘린다.
- 계산식은 [ERD.md의 정산 계산식](ERD.md#정산-계산식).

## Redis를 쓰는 곳과 장애 때

| 용도 | 방식 | Redis가 죽으면 |
| --- | --- | --- |
| 상품 상세·목록 캐시 | TTL 30초, 쓰기 커밋 뒤 무효화(목록은 버전 키) | DB에서 읽는다 |
| 선착순 재고 선점 | Lua로 확인과 차감을 한 번에 | 선점을 건너뛰고 DB 조건부 UPDATE만 쓴다 |
| 요청 제한 | 슬라이딩 윈도우 근사 | 제한 없이 통과 |
| 로그인 잠금 | 이메일별 실패 횟수 | 잠그지 않고 통과 |
| 정산 락 | 날짜별 키 | 서킷 브레이커가 열려 건너뜀 |
| 소셜 로그인 일회용 코드 | 60초 | 소셜 로그인 실패 (Redis 필수) |

연결 타임아웃은 200ms이고, 연속 실패하면 서킷 브레이커가 잠시 호출을 건너뛰어 요청이 느려지지 않게 한다.

## 배치 작업

| 작업 | 클래스 | 주기 |
| --- | --- | --- |
| 일 정산 | `SettlementService` | 매일 01:00 |
| 주문 만료 | `OrderExpiryService` | 1분 |
| 환불 복구 | `RefundRecoveryService` | 1분 |
| 결제 취소 재시도 | `CancelRetryService` | 1분 |
| 멈춘 건 알림 | `StuckMoneyAlert` | 10분 |
| 알림 정리 | `NotificationCleanupService` | 매일 03:30 |

한 대에서만 돈다는 전제다. 서버를 여러 대로 늘리면 정산은 락이 막아 주지만 나머지 배치는 `SKIP LOCKED`나 락이 필요하다.

## 테스트

- 통합 테스트는 Testcontainers로 실제 PostgreSQL·Redis를 띄워 돌린다 (Docker 필요). 결제·환불·정산·권한·요청 제한·캐시·선착순을 한 흐름씩 확인한다.
- PortOne 호출은 테스트에서 대체한다. 테스트용 설정은 `src/test/resources/application.properties`.
- 부하는 k6(`perf/`)로 상품 조회, 선착순, 정산을 재서 [성능 측정](performance.md)에 기록했다.
