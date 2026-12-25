# 03. API 설계 (API Design)

> PickDeal — REST API 초안 및 공통 규약
> 본 문서는 MVP 범위(`docs/01` 3장)에 대응한다. 확장 API는 별도 표기한다.
> 최초 작성: 2026-05-20 · 현재 상태 확인: 2026-12-24
> MVP 표의 API는 현재 모두 구현돼 있다. 3차 API는 방향만 기록하며 아직 구현하지 않는다.

---

## 1. 공통 규약

### 1.1 기본

- Base URL: `/api/v1`
- CORS: 운영 Compose는 `CORS_ALLOWED_ORIGINS`에 지정한 정확한 frontend origin만 허용한다(빈 값은 교차 origin 미허용). 쿠키 credentials는 허용하지 않으며, CORS와 별개로 공개 조회 모드의 쓰기 차단을 유지한다. 설정·배포 절차는 `docs/06`을 따른다.
- 공개 조회용 `compose` 프로필은 `pickdeal.read-only=true`로 공개 쓰기를 `403 / READ_ONLY`로 거부한다. 명시적으로 활성화하고 토큰 인증에 성공한 §5의 수집 전용 POST 두 개만 예외다. 수집기의 내부 DB 저장은 영향을 받지 않는다. 기본 로컬 실행은 기존 쓰기 API를 유지한다.
- 포맷: `application/json; charset=utf-8`
- 인증: 사용자 로그인은 **MVP 없음**(단일 사용자). 내부적으로 고정 `user_id`(예: `1`)를 사용한다. 설정·기존 수동 등록 API는 공개 쓰기를 차단한다(`docs/06`). 원격 수집 API만 별도 Bearer 토큰을 사용하며, 사용자 인증이나 다른 쓰기 권한을 부여하지 않는다.
- 시간 포맷: ISO-8601 문자열. 직렬화 시간대는 **`Asia/Seoul`(KST)**을 사용한다(예: `2026-05-20T20:36:00+09:00`).
- 통화/금액: `price`·`originalPrice`는 JSON 숫자이며 `currency`를 함께 둔다. KRW는 원 단위 정수, USD는 달러 단위 소수점 최대 2자리(예: `382.76`)다. 환율 환산이나 센트 정수로의 변환은 하지 않는다.

### 1.2 공통 응답 래퍼

성공 응답:

```json
{
  "data": { /* 리소스 또는 목록 */ },
  "meta": { /* 페이지네이션 등 (선택) */ }
}
```

에러 응답:

```json
{
  "error": {
    "code": "NOT_FOUND",
    "message": "Deal not found: 1024"
  }
}
```

- `code`: 머신이 분기할 수 있는 상수 문자열(스크리밍 스네이크 케이스). 리소스별로 나누지 않고 아래 1.3의 공통 코드만 쓴다. 기준은 `ErrorCode`다.
- `message`: 원인 설명. 화면 문구로 그대로 노출하는 것을 전제로 하지 않는다.
- `details`: 필드 검증 오류 등 부가 정보 배열(**선택/예약**). 현재 구현은 사용하지 않으며, 검증 실패 메시지는 `message`에 합쳐 반환한다.

> 구현 메모: 성공/에러는 단일 응답 타입 `ApiResponse{data, meta, error}`에서 비어 있는 필드를 직렬화 시 생략(`@JsonInclude(NON_NULL)`)해 위 두 봉투 형태로 나간다.

### 1.3 HTTP 상태 코드

| 코드 | 사용 상황 |
| --- | --- |
| 200 | 조회/수정 성공 |
| 201 | 생성 성공(키워드 등록 등) |
| 204 | 삭제 성공(본문 없음) |
| 400 | 잘못된 요청(검증 실패) (`BAD_REQUEST`) |
| 401 | 수집기 토큰 누락·불일치 (`UNAUTHORIZED`) |
| 403 | 공개 조회 환경에서 쓰기 요청 (`READ_ONLY`) |
| 404 | 리소스 없음, 없는 경로 (`NOT_FOUND`) |
| 405 | 수집 API의 POST 외 메서드 (`METHOD_NOT_ALLOWED`) |
| 409 | 충돌(중복 키워드 등) (`DUPLICATE_RESOURCE`) |
| 413 | 수집 요청 본문 1MiB 초과 (`PAYLOAD_TOO_LARGE`) |
| 500 | 서버 오류 (`INTERNAL_ERROR`) |

### 1.4 페이지네이션 규약

- 방식: **offset 기반**을 기본으로 한다. cursor 기반 전환 조건은 아래 6장을 따른다.
- 쿼리 파라미터: `page`(0부터), `size`(기본 20, 최대 100).
- 유효한 정수 범위의 `page`가 마지막 페이지를 넘으면 빈 목록과 `hasNext=false`를 반환한다. 페이지 위치 계산은 정수 오버플로 없이 처리한다.
- 응답 `meta` 형식:

```json
{
  "meta": {
    "page": 0,
    "size": 20,
    "totalElements": 137,
    "totalPages": 7,
    "hasNext": true
  }
}
```

---

## 2. 딜 (Deals)

### 2.1 핫딜 목록 조회

```
GET /api/v1/deals
```

쿼리 파라미터:

| 파라미터 | 타입 | 필수 | 기본값 | 설명 |
| --- | --- | --- | --- | --- |
| `page` | int | N | 0 | 페이지 번호(0부터) |
| `size` | int | N | 20 | 페이지 크기(최대 100) |
| `sort` | enum | N | `latest` | `latest`(게시 최신순) \| `discount`(할인율 높은순) |
| `sourceId` | long[] | N | - | 특정 출처만 필터(미지정 시 표시 상태 출처 전체) |
| `shopName` | string[] | N | - | 반복 파라미터로 판매처 복수 선택(OR). 등록된 별칭은 대표 이름으로 비교하며 미등록 이름은 대소문자 포함 정확히 일치. 미지정은 전체 |
| `interestOnly` | boolean | N | 생략 | 전체 탭은 `false`, 관심 탭은 `true`. 생략 시 기존 관심 필터 정책 적용 |
| `hideEnded` | boolean | N | `false` | `true`이면 표시/조회 조건을 통과한 그룹에 ACTIVE 구성원이 없는 카드를 제외. 페이지네이션 전에 적용 |
| `category` | string | N | - | 픽딜 분류 코드: PC, DIGITAL, FOOD, LIVING, FASHION, GAME, BENEFIT, ETC |
| `q` | string | N | - | 추가 검색어(제목·저장된 본문에서 공백으로 구분한 모든 단어 포함, 선택) |

API는 `latest`와 `discount`를 모두 지원한다. 현재 홈 UI는 수집 데이터의 정가·할인율 확보율이 낮아 `latest`만 사용하며 할인율 정렬 선택 UI는 제공하지 않는다.

> 요청 `category`는 위 코드만 허용하며 미지정·빈 값은 전체다. 기존 분류명 URL과 알 수 없는 코드는 400 / BAD_REQUEST로 처리하며 호환 변환하지 않는다. 응답 `category`는 기존 저장값을 유지하고, `categoryCode`·`categoryName`으로 조회용 분류를 제공한다. 목록 응답은 대표 Deal, 상세 응답은 요청한 Deal 기준이다.

서버 측 목록 필터 규칙(`docs/01` 3.2 준수):

1. 사용자가 **숨김 처리한 출처**의 딜은 제외한다.
2. **제외 키워드**가 제목/요약에 포함된 딜은 제외한다.
3. **관심 키워드** — GET /api/v1/deals의 선택 파라미터 `interestOnly=false`는 일치 여부와 무관하게 전체를 반환하고, `true`는 일치하는 카드만 반환한다(미등록 시 0건). 생략하면 기존 클라이언트를 위해 등록된 경우에만 관심 필터를 적용한다. 두 정렬 모두 제외·출처 조건과 matchedKeywords는 유지한다.

> GET /api/v1/deals/interest-updates?after=0 — 브라우저별 신규 표시용 조회. after는 0 이상인 이전 커서다. ApiResponse의 data에 configured(관심 키워드 등록 여부), count(검색·선택 필터 전 신규 관심 카드 수), cursor(신규 카드 중 가장 큰 기준 ID, 없으면 0)를 반환한다. 숨긴 출처와 제외 키워드를 적용한 카드별 최소 Deal ID가 after보다 클 때만 센다. 클라이언트는 커서를 감소시키지 않는다. ID 발급 순서 기준이므로 동시 등록의 커밋 순서와 다를 수 있고, 기존 글의 키워드 변경을 개별 읽음으로 추적하지 않는다.

출처 표시/`sourceId`/`shopName` 조건을 통과한 Deal을 먼저 `DealGroup` 단위로 묶고, 검색어·카테고리·키워드는 그룹 구성원 중 일치하는 항목이 있는지 확인한다. 대표 카드와 출처 수 역시 이 조건을 통과한 구성원 기준이다. 제외 키워드는 구성원 하나라도 일치하면 그룹 전체를 제외한다. 정렬과 페이지네이션은 그룹화 다음에 적용하므로 `meta.totalElements`는 원본 게시글 수가 아니라 실제 카드 수다.

`q`는 공백으로 단어를 구분하여 대소문자를 무시하고 AND로 적용한다. 각 단어는 제목 또는 저장된 본문 중 어디에 있어도 되지만, 모든 단어가 같은 원본 Deal에 있어야 한다. 단어 순서·중복은 결과에 영향을 주지 않으며 빈 값·공백만 있는 값은 검색하지 않는다. 등록된 관심·제외 키워드는 단어로 나누지 않고 기존 문자열 포함 규칙을 적용한다.

`sort=latest`는 위 그룹·필터·정렬·offset 페이지 처리를 DB 쿼리로 수행해 이번 페이지 카드만 고르고, 그 카드의 구성원만 읽어 대표 카드·상태·일치 키워드를 만든다(`DealListQueryRepository`). 카테고리 매핑과 쇼핑몰 별칭은 SQL에 복제하지 않고 애플리케이션이 허용 값 목록으로 바꿔 넘긴다. 게시 시각이 같은 카드는 카드 키(그룹 ID, 단독 Deal은 음수 ID) 내림차순으로 고정한다. `sort=discount`는 대표 Deal 기준이라 노출 가능한 Deal 전체를 메모리에서 처리하는 기존 방식을 유지하며 현재 화면에서는 쓰지 않는다.

> 기본은 종료(EXPIRED)/품절(SOLD_OUT) 딜도 목록에 **포함**하며 `status`로 구분한다. `hideEnded=true`일 때만 그룹 집계 상태가 ACTIVE인 카드를 반환한다. 구성원 개별 삭제가 아니므로 활성 글과 종료 글이 섞인 그룹의 출처 수·링크는 보존한다. 검색·카테고리·키워드와 AND로 적용하고 `meta`도 제외 후 기준이다. DB에 저장된 상태만 사용하며 추가 수집 요청은 하지 않는다. 카테고리·쇼핑몰 선택지 API에는 영향을 주지 않는다.

응답 예시:

```json
{
  "data": [
    {
      "id": 1024,
      "title": "샘플 SSD 1TB 특가",
      "price": 89000,
      "originalPrice": 129000,
      "discountRate": 31,
      "currency": "KRW",
      "category": "전자제품",
      "categoryCode": "DIGITAL",
      "categoryName": "디지털/가전",
      "shopName": "샘플몰",
      "commentCount": 18,
      "thumbnailUrl": "https://.../thumb.jpg",
      "sourceId": 3,
      "sourceName": "샘플커뮤니티",
      "groupId": 51,
      "sourceCount": 2,
      "sourceNames": ["루리웹", "퀘이사존"],
      "postedAt": "2026-05-20T18:10:00+09:00",
      "collectedAt": "2026-05-20T18:12:00+09:00",
      "status": "ACTIVE",
      "statusStale": false,
      "matchedKeywords": ["ssd"]
    }
  ],
  "meta": { "page": 0, "size": 20, "totalElements": 137, "totalPages": 7, "hasNext": true }
}
```

> 목록 응답은 카드 렌더링에 필요한 요약 필드만 포함한다(본문/원문 링크 등은 상세에서 제공).
> `shopName`은 출처 게시글이 표시한 판매몰 이름을 표준화하지 않고 저장한 nullable 문자열이다. 제목 관례에서 보완할 수는 있지만 Shop 리소스로 해석하지 않는다.
> `commentCount`는 해당 출처의 원문 게시글에서 마지막으로 확인한 댓글 수다. 출처가 제공하지 않거나 확인할 수 없으면 `null`이며, 여러 출처의 값을 합산하거나 긍정 반응으로 해석하지 않는다.
> `id`, `sourceId`, `sourceName`, `commentCount`와 상품 요약 필드는 그룹 대표 Deal 기준이다. `sourceCount`와 `sourceNames`는 현재 출처 표시/필터 조건을 통과한 구성원 기준이다. `groupId`는 그룹이 없으면 `null`이다. 그룹 상태는 하나라도 활성이라면 `ACTIVE`, 모두 종료된 경우 품절 우선으로 집계한다. `statusStale`은 `ACTIVE`인 글을 출처 목록에서 3일 넘게 확인하지 못했을 때 `true`이며, 그룹은 활성 구성원이 모두 그럴 때만 `true`다. 종료·품절은 항상 `false`다. `status`와 `hideEnded` 결과는 바꾸지 않는다. `matchedKeywords`는 현재 목록에 포함된 그룹 구성원 중 하나라도 제목·본문에 포함한 관심 키워드를 등록 순으로 담는다. 매칭은 필터와 같은 포함 규칙(대소문자 무시)이며, 관심 키워드가 없으면 빈 배열이다.

### 2.2 카테고리 목록 조회

```
GET /api/v1/deals/categories
```

표시 출처의 딜(종료/품절 포함)을 조회 시 분류하여 존재하는 분류만 중복 없이 반환한다. 검색·키워드·조회 출처·쇼핑몰 조건에 종속되지 않는다. null·공백·미등록 원본도 ETC에 포함한다. 정렬은 PC → DIGITAL → FOOD → LIVING → FASHION → GAME → BENEFIT → ETC 순서다.

```json
{ "data": [{"code":"PC","name":"PC/하드웨어"}, {"code":"GAME","name":"게임/SW"}, {"code":"ETC","name":"기타"}] }
```

분류는 `DealCategory`에서 출처 코드별 정확 일치를 우선 적용하고 공통 정확 일치 규칙으로 보완한다. 제목 추측·부분 일치는 하지 않는다. 저장·수집 로직, DB 컬럼, 과거 데이터는 변경하지 않는다.

| 코드 | 표시 이름 | 원본 분류 |
|---|---|---|
| PC | PC/하드웨어 | PC/하드웨어, PC |
| DIGITAL | 디지털/가전 | 가전/TV, 가전/가구, 노트북/모바일, 디지털, 전자, 전자제품 |
| FOOD | 식품/건강 | 식품, 식품/건강; 퀘이사존의 생활/식품 |
| LIVING | 생활/가구 | 생활용품, 생활, 가구 |
| FASHION | 패션/잡화 | 의류, 의류/잡화, 패션/의류 |
| GAME | 게임/SW | 게임/SW, 게임S/W, 게임H/W |
| BENEFIT | 상품권/혜택 | 모바일/상품권, 상품권/쿠폰, 포인트/래플 |
| ETC | 기타 | 기타, 미등록, null·공백 |

쿨엔조이 출처별 분류는 PC관련 → PC, 가전·모바일 → DIGITAL, 게임 → GAME, 식품 → FOOD, 의류잡화·화장품 → FASHION, 쿠폰·이벤트 → BENEFIT, 인터넷·기타 → ETC로 매핑한다. 출처 원문은 보존하며 조회 시 적용하므로 기존 저장 데이터도 DB 변경 없이 반영된다. 모바일에는 통신 요금제, 이벤트에는 여러 상품 행사가 섞일 수 있으며 제목으로 재분류하지 않는다.

복합 분류는 개별 상품의 정확한 분류를 보장하지 않는다. 퀘이사존 fixture의 생활/식품에서 크래미·커피 표본을 확인해 FOOD로 배치했다. 가전/가구는 DIGITAL에 묶으며 가구가 섞일 수 있다. 원본 분류는 상세에서 함께 표시한다. 저장값에는 기존 최소 별칭 정규화가 포함될 수 있다.

프런트·백엔드를 동일 계약으로 함께 배포해야 한다. 구버전 프런트의 분류명 요청은 지원하지 않는다.

### 2.2.1 쇼핑몰 목록 조회

`GET /api/v1/deals/shops`

DB의 표시 출처 딜(종료/품절 포함)에 저장된 `shopName`에 아래 별칭을 적용한 뒤 대표 이름별 수집 게시글 수 내림차순, 동률이면 이름 오름차순으로 중복 없이 반환한다. 그룹에 묶인 글도 각각 집계하며 고유 상품 수를 의미하지 않는다. 건수는 응답에 포함하지 않는다. null·공백 이름은 제외한다. 카테고리 목록처럼 현재 검색·키워드·출처·쇼핑몰 조회 필터에는 종속되지 않는다. 별도 Shop 엔티티는 없다.

| 등록 이름(영문 대소문자 무시) | 대표 이름 |
| --- | --- |
| 카카오, 카카오쇼핑, 카카오 쇼핑, 카카오톡딜, 카카오 톡딜 | 카카오쇼핑 |
| G마켓, 지마켓 | 지마켓 |
| 네이버, 네이버쇼핑 | 네이버 |
| 네이버페이, 🥤네이버페이 | 네이버페이 |

목록과 `shopName` 필터 양쪽에 같은 규칙을 적용하므로 과거 별칭 URL도 동일한 결과를 조회한다. 중복 별칭을 선택해도 결과는 중복되지 않는다. 미등록 이름은 원문 그대로 정확히 비교하며 부분 일치·유사도·기호 제거는 하지 않는다. `카카오선물하기`·`네이버페이`는 합치지 않는다. 저장된 원문과 딜 응답의 `shopName`, 상품 자동 그룹 판정 규칙은 변경하지 않는다. 기존 데이터에도 조회 시 적용하므로 DB 일괄 갱신은 필요 없다.

응답 예: `{ "data": ["11번가", "네이버", "쿠팡"] }`

선택은 `?shopName=네이버&shopName=쿠팡`처럼 반복 파라미터로 전달한다. 쉼표는 구분자가 아닌 이름의 일부다. 존재하지 않는 이름은 결과 0건이며, 미지정 시 이름 없는 딜도 포함한다.

### 2.3 핫딜 상세 조회

```
GET /api/v1/deals/{id}
```

응답 예시:

```json
{
  "data": {
    "id": 1024,
    "title": "샘플 SSD 1TB 특가",
    "description": "행사 상세 설명 ...",
    "price": 89000,
    "originalPrice": 129000,
    "discountRate": 31,
    "currency": "KRW",
    "category": "전자제품",
    "categoryCode": "DIGITAL",
    "categoryName": "디지털/가전",
    "shopName": "샘플몰",
    "commentCount": 18,
    "thumbnailUrl": "https://.../thumb.jpg",
    "originalUrl": "https://source.example.com/deal/abc",
    "productUrl": "https://shop.example.com/products/123",
    "sourceId": 3,
    "sourceName": "샘플커뮤니티",
    "groupId": 51,
    "sourceCount": 2,
    "sourceNames": ["루리웹", "퀘이사존"],
    "sourcePosts": [
      {
        "dealId": 1024,
        "sourceId": 3,
        "sourceName": "샘플커뮤니티",
        "title": "샘플 상품 원문 제목",
        "price": 29900,
        "currency": "KRW",
        "shopName": "샘플 판매처",
        "originalUrl": "https://source.example.com/deal/abc",
        "productUrl": "https://shop.example.com/products/123",
        "commentCount": 18,
        "postedAt": "2026-05-20T18:10:00+09:00",
        "status": "ACTIVE",
        "statusStale": false
      }
    ],
    "externalId": "abc",
    "postedAt": "2026-05-20T18:10:00+09:00",
    "collectedAt": "2026-05-20T18:12:00+09:00",
    "lastSeenAt": "2026-05-20T19:32:00+09:00",
    "status": "ACTIVE",
    "statusStale": false
  }
}
```

- `originalUrl`은 수집 출처의 커뮤니티 원문 게시글이고, `productUrl`은 원문이 별도 제공한 HTTP(S) 구매 링크다. 두 값의 의미를 합치거나 서로 대체하지 않는다.
- `lastSeenAt`은 출처 목록에서 마지막으로 확인한 시각이다. `collectedAt`(최초 수집)과 다르며 재수집할 때마다 갱신한다. `statusStale`은 요청한 Deal과 `sourcePosts` 각 글에 따로 제공한다.
- `productUrl`은 상세 수집에 성공한 Deal에만 있을 수 있는 nullable 값이다. 없으면 화면은 원문 링크만 제공한다.
- `sourcePosts`는 같은 `DealGroup`의 출처별 원본 게시글이며 그룹이 없으면 현재 Deal 한 건을 반환한다. 기존 `/deals/{id}` URL과 상단 상세 필드는 요청한 Deal 기준으로 유지한다.
- 각 `sourcePosts`의 `title`, `price`, `currency`, `shopName`은 해당 게시글의 저장값이다. 가격·판매처·댓글의 미확인은 null이며 출처 간 합산하거나 대표값으로 대체하지 않는다. 게시 시각 내림차순으로 제공한다.
- 존재하지 않으면 404 + `code: NOT_FOUND`.

### 2.4 (선택) 딜 수동 등록 — 내부용

> MVP에서 더미 데이터를 채우기 위한 선택적 내부 API. 공개 UI는 두지 않는다. 시드로 대체 가능(`docs/04`).

```
POST /api/v1/internal/deals
```

요청 본문(주요 필드): `title`, `price`, `originalPrice`, `currency`, `category`, `shopName`, `thumbnailUrl`, `originalUrl`, `productUrl`, `sourceId`, `externalId`, `postedAt`.
- `shopName`은 100자 이하의 선택값, `productUrl`은 HTTP(S) 형식의 2,000자 이하 선택값이다.
- `sourceId + externalId` 조합은 유니크. 중복 시 409 + `code: DUPLICATE_RESOURCE`.

---

## 3. 출처 (Sources)

### 3.1 출처 목록 조회

```
GET /api/v1/sources
```

- 등록된 출처와 현재 사용자의 표시/숨김 상태를 함께 반환한다.

```json
{
  "data": [
    { "id": 1, "name": "샘플커뮤니티", "baseUrl": "https://a.example.com", "visible": true },
    { "id": 2, "name": "딜사이트B",    "baseUrl": "https://b.example.com", "visible": false }
  ]
}
```

### 3.2 출처 표시/숨김 설정

```
PATCH /api/v1/sources/{id}/visibility
```

요청 본문:

```json
{ "visible": false }
```

응답: 200 + 갱신된 출처 항목. 설정은 `source_visibility` 테이블(`user_id` 포함)에 저장한다(`docs/04`).
- 존재하지 않는 출처면 404 + `code: NOT_FOUND`.

---

## 4. 키워드 (Keywords)

> 관심(`INTEREST`) / 제외(`EXCLUDE`) 두 타입을 하나의 리소스로 관리한다.

### 4.1 키워드 목록 조회

```
GET /api/v1/keywords?type=INTEREST   # type 생략 시 전체
```

```json
{
  "data": [
    { "id": 11, "keyword": "SSD",   "type": "INTEREST", "createdAt": "2026-05-20T17:00:00+09:00" },
    { "id": 12, "keyword": "리퍼", "type": "EXCLUDE",  "createdAt": "2026-05-20T17:01:00+09:00" }
  ]
}
```

### 4.2 키워드 등록

```
POST /api/v1/keywords
```

요청 본문:

```json
{ "keyword": "SSD", "type": "INTEREST" }
```

- `type`: `INTEREST` | `EXCLUDE`.
- `keyword`: 공백 trim, 1~50자, 빈 문자열 불가(400 + `code: BAD_REQUEST`).
- 동일 `user_id + keyword + type` 중복 시 409 + `code: DUPLICATE_RESOURCE`.
- 성공 시 201 + 생성된 항목.

### 4.3 키워드 삭제

```
DELETE /api/v1/keywords/{id}
```

- 성공 시 204(본문 없음).
- 존재하지 않으면 404 + `code: NOT_FOUND`.

---

## 5. 원격 수집 전용 API

수신 서버와 DB 없는 로컬 수집기의 전송 모드가 구현됐다. 실제 운영 연결은 별도 검증 후 적용한다.
`pickdeal.collector.ingress.enabled=false`가 기본이며 비활성 시 두 경로는 404다.
활성 시 `Authorization: Bearer <collector-token>`을 매 요청에 전송한다. 토큰 누락·오류는
본문 파싱 전에 401, 인증 후 POST 외 메서드는 405다. 끝의 `/`를 붙이지 않는다.
수집기는 서버 간 HTTPS로 호출하며, 토큰은 브라우저/Vercel에 전달하지 않는다.

### 5.1 기존 ID 확인

`POST /api/v1/internal/collected-deals/known-external-ids`

```json
{"sourceCode":"ppomppu","externalIds":["735731","735730"]}
```

```json
{"data":{"knownExternalIds":["735730"],"hasCollectedDeals":true}}
```

- ID 목록은 1~150개, 각 값은 1~200자리 양의 숫자 문자열이다. 응답은 요청 순서로 중복 제거한다.
- 해당 출처의 저장된 ID만 반환한다. 신규 판별을 위한 조회일 뿐 예약/저장 잠금은 아니다.
- `hasCollectedDeals`는 해당 출처에 딜이 하나라도 있는지 나타내므로 향후 bootstrap 판별에 쓸 수 있다.
- 출처가 아직 DB에 없으면 빈 목록/false이며 조회만으로 출처를 생성하지 않는다.

### 5.2 수집 결과 전송

`POST /api/v1/internal/collected-deals`

```json
{
  "sourceCode":"ppomppu",
  "deals":[{
    "externalId":"735731",
    "originalUrl":"https://www.ppomppu.co.kr/zboard/view.php?id=ppomppu&no=735731",
    "shopName":"판매몰",
    "title":"상품 이름 (24,800원/무료)",
    "price":24800,
    "category":"디지털",
    "commentCount":null,
    "thumbnailUrl":null,
    "ended":false,
    "postedAt":"2026-09-20T14:07:27+09:00",
    "productUrl":null
  }]
}
```

```json
{"data":{"received":1,"created":1,"updated":0}}
```

- 출처 코드는 `quasarzone`, `ruliweb`, `ppomppu`만 받는다. 표시명·기본 URL은 서버가 정한다.
  DB에서 비활성인 출처는 400으로 거부한다. 출처별 로컬 수집기 enable 설정과는 별개다.
- 배치는 1~150건. null 항목·중복 externalId·잘못된 항목이 하나라도 있으면 전체 요청을 거부한다.
- 필수: `externalId`, `originalUrl`, 판매처 말머리를 뺀 `title`.
  `ended`는 nullable boolean이다. true는 종료, false는 활성, null/생략은 미확인으로 기존 상태를 유지한다.
  신규 딜의 종료 여부가 미확인이면 기존 모델의 ACTIVE로 등록하며 판매 가능 여부를 보장하지 않는다.
  `shopName`을 붙인 실제 저장 제목은 300자 이하, shopName 100자, category 50자 이하다.
- 가격은 nullable이며 0 이상, 정수부 최대 19자리·소수부 최대 2자리다. `currency`는 `KRW` 또는 `USD`이며 생략하면 기존 수집기와 호환되도록 `KRW`로 처리한다. KRW의 소수 금액은 거부한다. 금액과 통화를 함께 저장·갱신하며, 가격 미확인 재수집은 기존 금액·통화를 보존한다. 댓글 수도 nullable 정수 0 이상이다.
- 원문 URL은 출처/게시글 ID가 일치하는 HTTPS 주소만 허용한다.
  퀘이사존 `/bbs/qb_saleinfo/views/{externalId}`, 루리웹 `/market/board/1020/read/{externalId}`,
  뽐뿌 `/zboard/view.php?id=ppomppu&no={externalId}`를 사용하고 다른 쿼리/fragment는 제외한다.
- 원문·썸네일 URL 1,000자, 상품 URL 2,000자 이하. 선택 URL은 HTTP(S), 사용자정보 없는 URL만 받는다.
  수신 서버가 이 URL에 접속하지는 않는다. 상품 URL과 원문 URL은 별도로 저장한다.
- postedAt은 nullable ISO-8601 offset 시각이며 없으면 서버 수신 시각을 사용한다.
  카테고리는 기존 정확 일치 정규화를 적용한다.
- 기존 `DealUpsertSupport`와 그룹화 로직을 재사용한다. 재전송은 `(source, externalId)`로 갱신하고
  상세 상품 URL·판매처가 빠졌다고 기존 값을 지우지 않는다. `updated`는 값이 실제 바뀐 수가 아니라
  기존 행 처리 수다. 동일 배치 재전송은 새 행을 만들지 않지만 오래된 서로 다른 배치의 순서 역전은 방지하지 않는다.
- 단일 서버의 수신 배치는 트랜잭션 커밋까지 직렬화하며 DB 유니크 제약도 유지한다.
  같은 출처의 OCI 스케줄러와 로컬 수집기를 동시에 실행하지 않는다. 저장 충돌은 전체 롤백 후 409다.
- 인증 후 본문은 Content-Length 유무와 관계없이 최대 1MiB, 초과 시 413이다.
  메모리 큐·영속 재전송 큐·자동 재시도는 이 API에 포함하지 않는다.

---

## 6. 확장 시 변경 예정 (참고)

> 아래는 MVP 구현 대상이 아니다. 확장 단계에서 추가/변경한다.

- **cursor 페이지네이션**: `GET /api/v1/deals?cursor=...&size=...`(`postedAt + 카드 키` 기반 키셋). 목록 처리는 offset 그대로 DB로 옮겼다(2026-10). 다음 페이지를 받는 사이 새 Deal이 수집되면 offset이 밀려 같은 카드가 다시 올 수 있어, 프론트가 이미 표시한 카드(그룹 ID, 없으면 Deal ID)를 제외한다. 삭제·필터 변화로 카드를 건너뛰는 문제가 확인되면 cursor 전환을 검토한다.
- **알림 구독 API**(2차): 관심 키워드 알림 on/off, 채널 설정.
- **댓글 요약 조회**(3차): `GET /api/v1/deals/{id}/comment-summary` — collector/AI 결과 노출(`docs/05`).
- **구매 판단 보조**(3차): `GET /api/v1/deals/{id}/buy-advice`.
- **인증**: 멀티유저 전환 시 모든 설정성 API에 `Authorization` 적용, `user_id`를 토큰에서 추출.

---

## 7. 엔드포인트 요약

| 메서드 | 경로 | 설명 | 단계 |
| --- | --- | --- | --- |
| GET | `/api/v1/deals` | 핫딜 목록(필터/정렬/페이지) | MVP |
| GET | `/api/v1/deals/{id}` | 핫딜 상세 | MVP |
| POST | `/api/v1/internal/deals` | 딜 수동 등록(내부용, 선택) | MVP(선택) |
| POST | `/api/v1/internal/collected-deals/known-external-ids` | 출처 내 기존 ID 일괄 확인 | 원격 수집·기본 비활성 |
| POST | `/api/v1/internal/collected-deals` | 수집 결과 배치 저장/갱신 | 원격 수집·기본 비활성 |
| GET | `/api/v1/sources` | 출처 목록 + 표시 상태 | MVP |
| PATCH | `/api/v1/sources/{id}/visibility` | 출처 표시/숨김 | MVP |
| GET | `/api/v1/keywords` | 키워드 목록 | MVP |
| POST | `/api/v1/keywords` | 키워드 등록 | MVP |
| DELETE | `/api/v1/keywords/{id}` | 키워드 삭제 | MVP |
| GET | `/api/v1/deals/{id}/comment-summary` | 댓글 요약 | 3차 |
| GET | `/api/v1/deals/{id}/buy-advice` | 구매 판단 보조 | 3차 |

---

## 8. 관련 문서

- 필드/제약/인덱스: `docs/04-database-design.md`
- 필터 우선순위 규칙: `docs/01-requirements.md` 3.2
- 화면-API 매핑: `docs/02-architecture.md` 4장
