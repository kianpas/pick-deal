# 04. 데이터베이스 설계 (Database Design)

> PickDeal — DB 테이블 초안 / 인덱스·제약 / PostgreSQL·MySQL 선택 기준 / 시드 전략
> 최초 작성: 2026-05-20 · 현재 상태 갱신: 2026-12-24
> 표준 DBMS: **PostgreSQL**(개발·운영 공통, MySQL 선택 시 5장 참고)
> **현재 상태**: 기본 로컬 실행은 기존 PostgreSQL `pickdeal` DB와 JPA `ddl-auto: update`를 유지한다. 새 Compose DB는 Flyway + `validate`를 사용한다. 일반 테스트는 H2 `create-drop`, 마이그레이션 전용 테스트는 Flyway + `validate`를 사용한다. 아래 테이블/제약/인덱스는 PostgreSQL 기준이다.

---

## 1. 설계 원칙

- MVP는 단일 사용자지만, 설정성 테이블에는 **`user_id`를 미리 둔다**(고정값 사용, 향후 멀티유저 대비).
- **`source_id + external_id` 유니크 제약**으로 같은 출처의 같은 글 중복 저장을 막는다. 교차 출처는 원본 Deal을 보존하고 nullable `group_id`로 연결한다.
- 시간 컬럼은 타임존 포함 타입(PostgreSQL `timestamptz`)을 사용한다. 애플리케이션 기준 시간대는 **`Asia/Seoul`(KST)**이며 API 직렬화도 KST로 한다(`docs/03` 1.1). `timestamptz`는 내부적으로 UTC로 저장되더라도 입출력 기준은 KST다.
- **마이그레이션**: 새 Compose DB는 `compose` 프로필에서 Flyway가 `db/migration/`의 SQL을 버전 순서대로 적용하고 JPA `ddl-auto: validate`로 검증한다. 기본 로컬 실행은 기존 DB 보존을 위해 Flyway를 끄고 `update`를 유지한다. Compose의 스키마 변경은 엔티티와 버전 SQL을 함께 수정한다. 적용된 SQL 파일은 변경하지 않고 다음 버전 파일을 추가한다.

---

## 2. 테이블 초안

### 2.1 `source` — 출처 사이트

| 컬럼 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | bigint | PK, auto | 출처 ID |
| `name` | varchar(100) | not null, unique | 출처 표시명 |
| `base_url` | varchar(500) | not null | 출처 기본 URL |
| `code` | varchar(50) | unique | 수집기 식별용 코드(예: `community_a`) |
| `active` | boolean | not null default true | 출처 자체 활성 여부(운영용) |
| `created_at` | timestamptz | not null default now() | 생성 시각 |

### 2.2 `deal` — 핫딜

| 컬럼 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | bigint | PK, auto | 딜 ID |
| `source_id` | bigint | FK→source.id, not null | 출처 |
| `external_id` | varchar(200) | not null | 출처 내 원본 식별자(dedup용) |
| `title` | varchar(300) | not null | 제목 |
| `description` | text | null | 본문/상세 설명 |
| `price` | numeric(21,2) | null | 판매가(KRW는 원 단위 정수, USD는 달러 단위 소수점 2자리) |
| `original_price` | numeric(21,2) | null | 정가(판매가와 동일한 통화·단위) |
| `discount_rate` | int | null | 할인율(%) — 저장 또는 계산값. 정렬용으로 컬럼 유지 권장 |
| `currency` | varchar(8) | not null default 'KRW' | 통화 코드 |
| `category` | varchar(50) | null | 정확한 별칭만 최소 정규화한 카테고리(미등록 값은 출처 원문 유지) |
| `shop_name` | varchar(100) | null | 출처 게시글이 표시한 판매몰 이름 원문(아직 표준화하지 않음) |
| `comment_count` | int | null | 해당 출처 원문 게시글에서 마지막으로 확인한 댓글 수 |
| `thumbnail_url` | varchar(1000) | null | 썸네일 URL |
| `original_url` | varchar(1000) | not null | 수집 출처의 커뮤니티 원문 게시글 링크 |
| `product_url` | varchar(2000) | null | 출처별 상세 Parser가 원문에서 선택한 HTTP(S) 상품·행사 링크 |
| `title_norm_hash` | varchar(64) | null | 판매몰 말머리·기호와 저장 가격으로 검증된 무료배송 접미사를 정리한 제목의 SHA-256 후보 키 (`docs/05` §5). 재수집 시 갱신 |
| `group_id` | bigint | FK→deal_group.id, null | 강한 일치로 연결된 교차 출처 그룹 |
| `status` | varchar(30) | not null default 'ACTIVE' | `ACTIVE` \| `EXPIRED` \| `SOLD_OUT` |
| `posted_at` | timestamptz | not null | 출처 게시 시각 |
| `collected_at` | timestamptz | not null default now() | 최초 수집·등록 시각. 현재 재수집 성공 시각으로 갱신하지 않음 |
| `last_seen_at` | timestamptz | null | 출처 목록에서 마지막으로 확인한 시각(V4). 재수집마다 갱신. V4 이전 행은 `updated_at`으로 채움. null이면 `collected_at`으로 해석 |
| `detail_checked_at` | timestamptz | null | 상세 페이지를 정상 확인한 시각(V4). 링크가 없는 글도 확인했으면 기록. V4 이전 행은 상품 URL이 있을 때만 채움 |
| `detail_attempts` | integer | not null default 0 | 상세 요청 실패 횟수(V4). 3회면 더 요청하지 않음 |
| `created_at` | timestamptz | not null default now() | 레코드 생성 시각 |

제약/인덱스:

- `UNIQUE (source_id, external_id)` — 동일 출처의 동일 딜 중복 방지(**dedup 1차 키**).
- `UNIQUE (group_id, source_id)` — 한 그룹에는 출처별 원본 Deal 하나만 연결(`group_id = null`은 허용).
- `INDEX (posted_at DESC)` — 최신순 정렬.
- `INDEX (discount_rate DESC)` — 할인율 정렬.
- `INDEX (source_id)` — 출처 필터.
- `INDEX (status)` — 활성 딜 필터.
- `INDEX (title_norm_hash)` — 교차 출처 중복 후보 탐색.
- `INDEX (group_id)` — 그룹 소속 Deal 조회.
- `INDEX (product_url)`, `INDEX (price)` — 교차 출처 그룹 후보 탐색(상품 URL·가격 일치, V3).
- 제목 포함 검색 최적화는 데이터량 증가 시 PostgreSQL `pg_trgm` GIN 인덱스 도입 고려(MVP는 불필요).

`shop_name`과 `product_url`은 수집 시 관측한 값을 그대로 보존한다. 현재는 별도 Shop 엔티티, 판매몰 표준 코드, canonical 상품 URL, 판매몰 상품 ID를 두지 않는다. 실제 데이터 분포가 쌓인 뒤 교차 출처 dedup에 필요할 때 추가한다.

### 2.3 `deal_group` — 교차 출처 동일 딜 그룹

| 컬럼 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | bigint | PK, auto | 그룹 ID |
| `representative_deal_id` | bigint | FK→deal.id, not null, unique | 정보가 가장 풍부한 대표 원본 Deal |
| `canonical_title` | varchar(300) | not null | 현재 대표 Deal의 표시 제목 |
| `created_at` | timestamptz | not null | 생성 시각 |
| `updated_at` | timestamptz | not null | 대표 변경 등 수정 시각 |

그룹은 원본 Deal을 합치거나 삭제하지 않는다. 자동 판정 규칙은 `docs/05-collector-design.md` 5장에서 관리하며, 이 문서는 `deal_group`과 `deal.group_id`의 저장 구조와 제약만 소유한다.

### 2.4 `source_visibility` — 출처 표시/숨김 설정 (사용자별)

| 컬럼 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | bigint | PK, auto | |
| `user_id` | bigint | not null | MVP 고정값(예: 1) |
| `source_id` | bigint | FK→source.id, not null | 출처 |
| `visible` | boolean | not null default true | 표시 여부 |
| `updated_at` | timestamptz | not null default now() | 갱신 시각 |

제약:

- `UNIQUE (user_id, source_id)` — 사용자×출처당 1행.
- 행이 없으면 기본 `visible = true`로 간주(레코드 없는 출처는 표시).

### 2.5 `keyword` — 관심/제외 키워드 (사용자별)

| 컬럼 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | bigint | PK, auto | |
| `user_id` | bigint | not null | MVP 고정값(예: 1) |
| `keyword` | varchar(50) | not null | 키워드(trim) |
| `type` | varchar(10) | not null | `INTEREST` \| `EXCLUDE` |
| `created_at` | timestamptz | not null default now() | 생성 시각 |

제약/인덱스:

- `UNIQUE (user_id, keyword, type)` — 동일 키워드 중복 등록 방지(API 409 대응).
- `INDEX (user_id, type)` — 필터링 시 타입별 조회.

---

## 3. ERD (개념)

모든 테이블은 `BaseTimeEntity`에 따라 `created_at`, `updated_at`을 모두 갖는다.
두 컬럼은 `timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP`이며, JPA 저장·수정 시각은 콜백이 갱신한다.
초기 SQL에는 enum 값 CHECK와 엔티티에 선언된 인덱스·유니크·외래키를 포함한다.

```
            ┌──────────────┐
            │   source      │
            │  id (PK)      │
            │  name (UQ)    │
            │  base_url     │
            │  code (UQ)    │
            └──────┬───────┘
                   │ 1
        ┌──────────┼─────────────┐
        │ N                      │ N
┌───────▼────────┐      ┌────────▼───────────┐
│     deal        │      │ source_visibility   │
│  id (PK)        │      │  id (PK)            │
│  source_id (FK) │      │  user_id            │
│  external_id    │      │  source_id (FK)     │
│  group_id (FK)  │      │  visible            │
│  ...            │      │  UQ(user_id,        │
│  UQ(source_id,  │      │     source_id)      │
│     external_id)│      │                     │
└────────────────┘      └────────────────────┘

          N │
            │ 1
┌───────────▼──────────────┐
│       deal_group          │
│  id (PK)                  │
│  representative_deal_id   │
│  canonical_title          │
└───────────────────────────┘

┌──────────────────┐
│     keyword       │   (source와 직접 FK 없음, user 설정)
│  id (PK)          │
│  user_id          │
│  keyword          │
│  type             │
│  UQ(user_id,      │
│     keyword,type) │
└──────────────────┘
```

- MVP에는 `user` 테이블을 만들지 않고 `user_id`를 고정값으로 둔다. 멀티유저 전환 시 `user` 테이블을 추가하고 FK를 연결한다.

---

## 4. 목록 조회 처리 (MVP)

목록은 활성화된 출처 중 사용자가 숨기지 않은 출처의 Deal을 대상으로 한다. `EXPIRED`와 `SOLD_OUT`도 포함하며 UI가 상태를 구분한다. `source.active = false`인 출처는 기존 Deal까지 목록에서 빠지므로, 수집만 멈출 때는 이 값이 아니라 수집기 설정을 끈다(`docs/06`).

최신순 목록은 출처 표시·`sourceId`·쇼핑몰 조건을 통과한 Deal을 카드 키(`group_id`, 없으면 음수 `id`)로 `group by`하고, 검색어·카테고리·관심/제외 키워드·종료 숨기기를 `having`의 구성원 조건(`max(case ...)`)으로 적용한 뒤 최신 `posted_at`과 카드 키로 정렬해 offset 페이지를 자른다. 같은 조건의 카드 수를 따로 센다. 검색어·키워드는 `lower(...) like`(특수문자 이스케이프)로 대소문자 무시 부분 일치를 적용한다. 측정 시점 데이터 양에서는 인덱스를 추가하지 않았으며, 검색 비용이 문제가 되면 `pg_trgm`을 검토한다. 필터 우선순위와 그룹 단위 동작은 `docs/01` 3.2와 `docs/03` 2.1이 소유한다.

할인율순만 `DealRepository.findVisibleDeals`로 대상 Deal 전체를 읽어 메모리에서 처리하며 현재 화면에서는 쓰지 않는다.

### 보관 기간

저장 용량과 목록·검색 조회 대상을 제한하기 위해 `posted_at`이 보관 기간(기본 90일)을 넘은 Deal을 삭제한다. `DealRetentionService`가 한 트랜잭션에서 다음 순서로 실행한다.

1. 모든 구성원의 `posted_at`이 기준보다 오래된 그룹의 `group_id` 연결을 끊는다. 최근 구성원이 하나라도 있는 그룹은 오래된 구성원·대표까지 그대로 둔다.
2. 구성원이 없는 `deal_group`을 삭제한다.
3. 그룹에 속하지 않고 어떤 그룹의 대표도 아닌 오래된 Deal을 삭제한다.

삭제는 되돌릴 수 없으며 보관용 별도 테이블은 두지 않는다. 한 그룹은 출처당 한 건만 가지므로 최근 구성원 때문에 남는 오래된 행은 출처 수 이내다. 삭제된 글이 다시 목록 수집 범위에 나타나면 새 Deal로 저장된다. 실행 주기·활성화는 `docs/06`을 따른다.

---

## 5. PostgreSQL vs MySQL 선택 기준

> 기본 권장: **PostgreSQL**. 아래는 선택 의사결정을 위한 비교다.

| 항목 | PostgreSQL | MySQL |
| --- | --- | --- |
| 텍스트 검색 | `pg_trgm`, GIN, 전문검색(FTS) 등 강력. 키워드 포함/유사도 검색 확장에 유리 | 기본 FULLTEXT 인덱스 제공(한글은 ngram parser 필요). 상대적으로 제약 |
| JSON | `jsonb` + 인덱싱 강력(수집 원문/메타 저장에 유리) | JSON 타입 지원하나 인덱싱/연산 기능이 상대적으로 약함 |
| 동시성/MVCC | 성숙한 MVCC, 복잡 쿼리에 강함 | 단순 읽기 위주 워크로드에서 가볍고 빠름 |
| 타임존 타입 | `timestamptz` 네이티브 | `TIMESTAMP`(UTC 변환) / `DATETIME` 구분 주의 필요 |
| 확장성(이 프로젝트 맥락) | dedup 해시, 향후 FTS/유사도, jsonb 원문 저장 등 확장 친화 | 운영 친숙도 높고 호스팅/매니지드 옵션 풍부 |
| 레퍼런스/생태계 | 풍부 | 매우 풍부(특히 국내 호스팅) |

선택 가이드:

- **PostgreSQL을 고른다** — 향후 텍스트 검색 고도화, jsonb 기반 수집 원문 저장, dedup/유사도 처리를 고려하면 본 프로젝트 방향과 가장 잘 맞는다.
- **MySQL을 고를 수 있는 경우** — 팀/호스팅 환경이 MySQL에 고정되어 있거나, 매니지드 MySQL 운영 편의가 중요한 경우. 단, 한글 전문검색은 ngram parser 설정이 필요하고 jsonb 수준의 기능은 기대하기 어렵다.

DBMS를 바꿔도 본 스키마는 거의 그대로 사용 가능하다(타입만 매핑: `timestamptz`→`TIMESTAMP`, `text`→`TEXT`, `boolean`→`TINYINT(1)` 등).

---

## 6. 시드 / 더미 데이터 전략 (MVP)

- **현재 구현**: 코드 기반 `config/SeedDataInitializer`가 데이터가 없을 때 기본 출처와 샘플 딜을 삽입한다. 이후 등록된 출처의 수집기가 실제 딜을 추가한다.
- 테스트에서는 H2 `create-drop`을 사용하므로 테스트 컨텍스트마다 스키마를 새로 만든다.
- 다른 선택지(향후 운영 DB 전환 시 고려):
  1. **Flyway 기준 데이터 마이그레이션**: 출처처럼 반드시 필요한 기준 데이터만 반복 가능하게 관리한다.
  2. **JSON import**: `docs`나 `backend/.../seed/*.json`을 애플리케이션 기동 시(로컬 프로파일 한정) 로드해 삽입.
  3. **내부 등록 API**(`POST /api/v1/internal/deals`)로 수동 삽입.
- `compose` 프로필은 `pickdeal.seed.enabled=false`로 샘플 출처·딜·키워드 삽입을 막는다. 기본 로컬 실행과 기존 H2 테스트의 Seed 동작은 유지한다. 실제 출처는 수집기가 등록하므로 V1에는 데이터를 넣지 않는다.
- 시드 딜은 `source_id + external_id` 유니크를 만족하도록 구성한다(중복 삽입 방지 확인용으로도 유용).

---

## 7. 향후 확장 시 스키마 변화 (참고)

확장 단계에 가면 `user`(멀티유저), `deal_comment`/`deal_comment_summary`(AI 요약), `keyword_alert`/`notification`(알림) 등이 추가될 수 있다. **구체 스키마는 각 기능에 착수할 때 설계한다**(아래는 참고 스키마).
- **사용자 추가**: `user` 테이블 신설, 기존 `user_id`에 FK 연결.
- **댓글/요약(3차)**: `deal_comment`(원문), `deal_comment_summary`(AI 요약 결과, 모델/생성시각 메타 포함) 테이블 추가. 상세 `docs/05`.
- **알림(2차)**: `keyword_alert`(구독 설정), `notification`(발송 이력).
- **수집 메타(2차)**: `collect_job`/`collect_log` 또는 jsonb 원문 컬럼/테이블 추가.

---

## 8. 관련 문서

- API 필드/응답: `docs/03-api-design.md`
- 필터 우선순위 규칙: `docs/01-requirements.md` 3.2
- 수집기/dedup/AI: `docs/05-collector-design.md`
