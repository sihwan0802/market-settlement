# ERD와 도메인 결정

## 확정한 설계 결정
| 항목 | 결정 | 이유 |
| --- | --- | --- |
| 정산 주기 | **일 정산**: 전일 00:00~24:00 결제 완료 매출 − 환불 | 배치 반복 측정이 쉽고 성능 테스트 데이터가 빨리 쌓임 |
| 수수료 | 판매자별 `fee_rate` (기본 10%), 정산 시점 값을 정산 행에 고정 저장 | 수수료율이 바뀌어도 과거 정산이 변하지 않게 |
| 금액 | 원 단위 정수 `BIGINT` | 부동소수점 오차 방지 |
| 환불 | 부분 환불 가능(주문 항목, 수량 단위), 환불은 **환불이 일어난 날**의 정산에서 차감 | 이미 정산한 날의 금액을 수정하지 않음 |
| 정산 멱등성 | `settlement(seller_id, settle_date)` 유니크, `settlement_item`의 원천 건 유니크 | 배치를 재실행해도 중복 정산이 없게 |
| 재고 | `inventory` 테이블 분리, `stock >= 0` 체크 | 재고 갱신 경합을 상품 조회와 분리 |
| 선착순 구매 | Redis에서 선점 후 DB 재고 확정 (M2에서 구현) | 초과 판매 0건, DB 부하 감소 |

## 상태값
- 주문 `orders.status`: `CREATED` → `PAID` → `CANCELED` / `REFUNDED`(전액) / `PARTIAL_REFUNDED`
- 결제 `payment.status`: `READY` → `PAID` / `FAILED` / `CANCELED`
- 환불 `refund.status`: `REQUESTED` → `COMPLETED` / `FAILED`
- 정산 `settlement.status`: `PENDING` → `APPROVED`(운영자) → `PAID`

## ER 다이어그램
```mermaid
erDiagram
    PRODUCT ||--o{ PRODUCT_REPORT : "reported by"
    MEMBER ||--o{ PRODUCT_REPORT : files
    MEMBER ||--o{ INQUIRY : asks
    REVIEW ||--o{ REVIEW_IMAGE : has
    MEMBER ||--o{ MEMBER_OAUTH : links
    MEMBER ||--o{ EMAIL_TOKEN : owns
    MEMBER ||--o{ NOTIFICATION : receives
    COUPON ||--o{ MEMBER_COUPON : issued
    MEMBER ||--o{ MEMBER_COUPON : owns
    MEMBER ||--o{ POINT_HISTORY : has
    ORDER_ITEM ||--o{ RETURN_REQUEST : returns
    PRODUCT ||--o{ PRODUCT_OPTION : offers
    PRODUCT_OPTION |o--o{ ORDER_ITEM : chosen
    ORDERS ||--o{ ORDER_SHIPPING : charges
    SELLER ||--o{ ORDER_SHIPPING : receives
    ORDER_ITEM ||--o| REVIEW : "reviewed by"
    PRODUCT ||--o{ REVIEW : has
    PRODUCT ||--o{ QUESTION : has
    MEMBER ||--o{ ADDRESS : saves
    MEMBER ||--o{ WISH : likes
    PRODUCT ||--o{ WISH : "liked by"
    MEMBER ||--o| SELLER : "is"
    MEMBER ||--o{ ORDERS : places
    SELLER ||--o{ PRODUCT : sells
    PRODUCT ||--|| INVENTORY : has
    ORDERS ||--|{ ORDER_ITEM : contains
    PRODUCT ||--o{ ORDER_ITEM : "ordered as"
    SELLER ||--o{ ORDER_ITEM : "sold by"
    ORDERS ||--o{ PAYMENT : "paid by"
    PAYMENT ||--o{ REFUND : refunds
    ORDER_ITEM |o--o{ REFUND : "refunded item"
    SELLER ||--o{ SETTLEMENT : receives
    SETTLEMENT ||--|{ SETTLEMENT_ITEM : details

    MEMBER {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar name
        varchar role "BUYER|SELLER|ADMIN"
        timestamptz created_at
    }
    SELLER {
        bigint id PK
        bigint member_id FK,UK
        varchar store_name
        numeric fee_rate "예: 0.1000"
        timestamptz created_at
    }
    PRODUCT {
        bigint id PK
        bigint seller_id FK
        varchar name
        bigint price
        varchar status "ON_SALE|SOLD_OUT|HIDDEN"
        boolean flash_sale "선착순 상품 여부"
        varchar description
        varchar image_url "외부 이미지 주소"
        varchar category "FASHION|BEAUTY|FOOD|LIVING|DIGITAL|HOBBY|ETC"
        timestamptz created_at
    }
    INVENTORY {
        bigint product_id PK,FK
        int stock "CHECK stock >= 0"
        timestamptz updated_at
    }
    ORDERS {
        bigint id PK
        bigint buyer_id FK
        varchar status
        bigint total_amount
        timestamptz ordered_at
        varchar recipient "배송지, 탈퇴 때 비움"
        varchar phone
        varchar address
    }
    ORDER_ITEM {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        bigint seller_id FK "정산용 비정규화"
        bigint unit_price
        int quantity
        bigint amount
        varchar delivery_status "READY|SHIPPED|DELIVERED"
        varchar tracking_no
    }
    PAYMENT {
        bigint id PK
        bigint order_id FK
        varchar portone_payment_id UK
        varchar idempotency_key UK
        bigint amount
        varchar status
        timestamptz paid_at
    }
    REFUND {
        bigint id PK
        bigint payment_id FK
        bigint order_item_id FK "null이면 전액"
        bigint amount
        int quantity
        varchar reason
        varchar status
        timestamptz refunded_at
        boolean by_seller "판매자가 먼저 돌려준 환불, 재고 복구 안 함"
    }
    SETTLEMENT {
        bigint id PK
        bigint seller_id FK
        date settle_date "seller_id와 유니크"
        bigint gross_sales
        bigint refund_amount
        numeric fee_rate "정산 시점 고정"
        bigint fee_amount
        bigint net_amount
        varchar status
        timestamptz created_at
        timestamptz approved_at
        bigint approved_by FK "확정한 관리자"
    }
    SETTLEMENT_ITEM {
        bigint id PK
        bigint settlement_id FK
        varchar source_type "SALE|REFUND"
        bigint source_id "order_item.id 또는 refund.id, source_type과 유니크"
        bigint amount "환불은 음수"
    }
```

구매자 부가 테이블(탈퇴하면 삭제): `address(member_id, recipient, phone, address)` 회원당 10개까지, `wish(member_id, product_id)` 기본키로 중복 방지.

리뷰는 주문 항목당 한 건(`review.order_item_id` 유니크, 수령확인 뒤에만), 문의는 `question(product_id, member_id, content, answer)`.

상품 사진은 `image(member_id, content_type, data)`에 저장하고 `product.image_url`이 `/api/images/{id}`를 가리킨다.

## 정지·숨기기·신고·공지·문의
- 회원 정지: `member.suspended_at`, `suspend_reason`. 정지된 회원은 로그인과 이미 받은 토큰이 막힌다. 관리자는 정지할 수 없다.
- 상품 숨기기: `product.blocked`, `block_reason`. 숨기면 `status`를 `HIDDEN`으로 바꾸고, 수정할 때 `blocked`이면 상태를 바꾸지 못한다. 해제하면 `ON_SALE`로 돌아간다(이전 상태는 저장하지 않는다). 판매자를 정지하거나 탈퇴시킬 때는 그 가게 상품을 모두 `HIDDEN`으로 바꾼다.
- 신고 `product_report(product_id, reporter_id, reason, detail, status)`: 회원당 상품 하나에 한 번만(유니크). 사유는 `FAKE|ILLEGAL|SPAM|ETC`, 상태는 `OPEN → RESOLVED(상품 숨김) | DISMISSED(기각)`. 숨기면 같은 상품의 열린 신고가 함께 닫힌다.
- 공지 `notice(title, body)`는 누구나 읽고 관리자만 쓴다. 고객 문의 `inquiry(member_id, title, body, status, answer)`는 상품 문의(`question`)와 별개로 사이트 전체에 대한 문의이며, 답하면 `ANSWERED`로 바뀌고 알림이 간다. 답변 대기는 회원당 5건까지.
- 입점 심사: `seller.status`는 `PENDING → APPROVED | REJECTED`. 반려되면 정보를 고쳐 다시 `PENDING`이 된다.
- 판매자 탈퇴: 회원은 비식별 처리하고 `seller`의 대표자·연락처만 지운다. 가게 이름·사업자번호는 거래 기록 보존용으로 남긴다.

## 상품 옵션
- 옵션이 있는 상품은 재고를 `product_option`에서 차감·복구하고, 단가는 상품 가격 + 추가금이다.
- `order_item`에 옵션 id와 주문 시점 옵션 이름을 남긴다. 지운 옵션은 `active=false`.
- 선착순 상품(Redis 선점)은 옵션을 둘 수 없다.

## 반품·교환
- 발송됐거나 수령확인 후 7일 안인 상품만 신청. 반품은 일부 수량 가능(`return_request.quantity`), 교환은 남은 수량 전체. 판매자가 회수 확인하면 반품은 환불, 교환은 같은 상품 재발송.
- 단순변심은 반품만 가능하고 가게 배송비를 환불액에서 뺀다 (`refund.shipping_fee`가 음수일 수 있다).
- 불량품은 돌려받아도 재고에 넣지 않는다.

## 소셜 로그인
- 카카오·구글 인증 코드 방식. 처음 온 사람은 구매자로 자동 가입(인증 완료, 비밀번호 해시 `!`), 같은 이메일의 기존 계정에는 자동으로 붙이지 않는다.
- 이메일은 제공자가 확인해 준 것만 쓰고, 없으면 `kakao-<id>@oauth.invalid`. 결과는 60초짜리 일회용 코드(Redis)로 넘기고 화면이 토큰으로 바꾼다.
- 로그인 시작 때 state 쿠키를 심어 돌아올 때 대조한다.

## 이메일 인증·비밀번호 재설정
- 메일 링크의 토큰은 원문을 저장하지 않고 SHA-256 해시만 `email_token`에 둔다. 사용·만료·새 발급 시 이전 링크는 못 쓴다.
- 인증 전에도 로그인은 되고 주문만 막는다 (`member.email_verified`, 기존 회원은 인증 완료로 이전).
- 메일 설정(`MAIL_HOST`)이 없으면 발송 대신 로그만 남긴다.

## 알림
- 이벤트를 처리하는 트랜잭션 안에서 notification 행을 같이 넣는다 (받는 사람은 SQL이 주문·상품·정산에서 찾는다).
- 주문 상태(결제·발송·환불·반품·교환), 문의·답변, 정산 확정, 적립금, 쿠폰 만료 임박(매일 03:30). 읽은 지 30일 지난 알림은 같은 배치가 지운다.

## 쿠폰·적립금
- 쿠폰은 관리자가 만들고 구매자가 코드를 입력해 받는다. 주문당 1장, 적립금과 함께 쓸 수 있다.
- 할인은 상품 금액의 절반까지. `orders.total_amount`는 할인 뒤 실제 결제금액이고, 할인은 상품 금액에 비례해 `order_item`에 나눠 둔다.
- 환불: 현금은 낸 금액만. 쓴 적립금은 돌려주고, 쿠폰은 주문의 모든 수량이 환불됐을 때만 다시 쓸 수 있다. 일부 수량 환불은 금액·할인·적립금을 누적 비율로 나눠 끝에 1원도 남지 않는다 (`refund.quantity`). 수령확인 때 적립한 분은 회수한다.
- 결제 전에 취소·만료된 주문은 쿠폰과 적립금을 모두 되돌린다.
- 발송 후 7일(`order_item.shipped_at`)이 지나면 배치가 대신 수령확인한다.
- 수령확인하면 낸 금액의 1% 적립. 환불하지 않은 수량 몫만 쌓고, 반품하면 그 수량 몫만 회수한다. `order_item.points_earned`는 지금 남아 있는 적립액.

## 배송비
- 가게별 배송비와 무료 기준. 주문 시점 금액을 `order_shipping`에 고정한다.
- 환불: 같은 주문의 그 가게 상품이 모두 환불될 때 마지막 환불에 배송비를 더한다 (`refund.shipping_fee`).
- 정산: 매출과 환불에 배송비가 포함되고, 수수료는 배송비를 뺀 금액에만 뗀다.

## 정산 계산식
```
gross_sales   = Σ 전일 PAID 주문의 order_item.amount (해당 판매자)
refund_amount = Σ 전일 COMPLETED 환불 금액 (해당 판매자의 항목)
refund_amount  = 전일 환불의 (현금 환불액 + 할인 몫). 할인은 플랫폼이 부담하므로 판매자 정산은 할인 전 금액
shipping_amount = 전일 결제된 배송비 − 전일 환불에 포함된 배송비
fee_amount    = floor((gross_sales − refund_amount − shipping_amount) × fee_rate)
net_amount    = gross_sales − refund_amount − fee_amount
```

### 정합성 검증 (M2 테스트에서 사용)
전체 기간에 대해 아래가 항상 성립해야 한다.
```
Σ 결제 완료 금액 − Σ 환불 금액 = Σ settlement.net_amount + Σ settlement.fee_amount
```
(정산 대기·미실행 일자는 제외하고 계산)

## 인덱스 (초안)
- `orders(buyer_id, ordered_at)`
- `order_item(seller_id, order_id)`
- `payment(order_id)`, `payment.portone_payment_id` 유니크, `payment.idempotency_key` 유니크
- `refund(payment_id)`, `refund(refunded_at)`
- `settlement(seller_id, settle_date)` 유니크
- `settlement_item(source_type, source_id)` 유니크
- 정산 배치 조회용 `payment(paid_at)`

## 열어 둔 질문
- 구매확정 단계를 둘지 (지금은 결제 완료 시점에 매출 인식)
- 환불 시 재고 복구 정책
- 한 주문에 여러 판매자 상품을 허용하는 것은 `order_item.seller_id`로 이미 지원
