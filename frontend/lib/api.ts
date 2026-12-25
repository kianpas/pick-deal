/**
 * 백엔드 API 클라이언트. `NEXT_PUBLIC_API_BASE_URL` 기반 fetch 래퍼.
 *
 * 응답 봉투({ data, meta } | { error })를 벗겨 호출부엔 알맹이만 돌려준다.
 * 에러 봉투/비정상 상태면 {@link ApiError}를 던진다.
 */

import type {
  ApiEnvelope,
  InterestUpdates,
  CreateKeywordRequest,
  DealDetail,
  DealCategory,
  DealSummary,
  KeywordItem,
  KeywordType,
  PageMeta,
  SourceItem,
} from "./api-types";
import { READ_ONLY } from "./runtime-config";

const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:8080";

/** 백엔드가 응답하지 않을 때 SSR·클라이언트 요청이 멈추지 않도록 끊는 시간. */
const REQUEST_TIMEOUT_MS = 10_000;

/**
 * 자주 바뀌지 않는 필터 목록의 서버 캐시 시간(초). 출처 표시 설정을 바꿀 수 없는
 * 조회 전용 모드에서만 적용한다 — 설정을 바꾸면 목록이 달라지므로 그 외에는 캐시하지 않는다.
 */
const FILTER_LIST_REVALIDATE_SECONDS = 300;
const filterListCache: RequestInit = READ_ONLY ? { next: { revalidate: FILTER_LIST_REVALIDATE_SECONDS } } : {};

/** 백엔드 에러 봉투 또는 비정상 HTTP 상태를 표현하는 예외. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<ApiEnvelope<T>> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      ...init,
      // 본문이 있을 때만 JSON 타입을 붙인다. GET에 붙이면 브라우저가 매번 CORS preflight를 보낸다.
      headers: {
        ...(init?.body != null ? { "Content-Type": "application/json" } : {}),
        ...(init?.headers ?? {}),
      },
      signal: init?.signal ?? AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === "TimeoutError") {
      throw new ApiError(504, "TIMEOUT", "API request timed out");
    }
    throw error;
  }

  // 204 No Content(키워드 삭제 등) 등 본문 없는 응답.
  if (response.status === 204) {
    return {};
  }

  // reverse proxy의 HTML 오류 페이지 등 JSON이 아닌 응답도 ApiError로 통일한다.
  let body: ApiEnvelope<T>;
  try {
    body = (await response.json()) as ApiEnvelope<T>;
  } catch {
    throw new ApiError(response.status, "INVALID_RESPONSE", response.statusText || "Invalid API response");
  }
  if (!response.ok || body.error) {
    throw new ApiError(
      response.status,
      body.error?.code ?? "UNKNOWN",
      body.error?.message ?? response.statusText,
    );
  }
  return body;
}

// ---- 딜 ----

export interface DealListParams {
  page?: number;
  size?: number;
  sort?: "latest" | "discount";
  sourceId?: number[];
  shopName?: string[];
  category?: string;
  q?: string;
  hideEnded?: boolean;
  interestOnly?: boolean;
}

export async function getInterestUpdates(after: number) {
  const result = await request<InterestUpdates>(`/api/v1/deals/interest-updates?after=${after}`);
  return result.data;
}

export interface DealListResult {
  items: DealSummary[];
  meta: PageMeta;
}

/** GET /api/v1/deals — 핫딜 목록(필터/정렬/페이지). */
export async function getDeals(params: DealListParams = {}): Promise<DealListResult> {
  const search = new URLSearchParams();
  if (params.page != null) search.set("page", String(params.page));
  if (params.size != null) search.set("size", String(params.size));
  if (params.sort) search.set("sort", params.sort);
  if (params.category) search.set("category", params.category);
  if (params.q) search.set("q", params.q);
  search.set("interestOnly", String(params.interestOnly === true));
  if (params.hideEnded) search.set("hideEnded", "true");
  params.sourceId?.forEach((id) => search.append("sourceId", String(id)));
  params.shopName?.forEach((name) => search.append("shopName", name));

  const query = search.toString();
  const envelope = await request<DealSummary[]>(`/api/v1/deals${query ? `?${query}` : ""}`);
  return { items: envelope.data ?? [], meta: envelope.meta as PageMeta };
}

/** GET /api/v1/deals/categories — 노출 중인 딜의 카테고리 목록(중복 없음, 정렬). */
export async function getDealCategories(): Promise<DealCategory[]> {
  const envelope = await request<DealCategory[]>("/api/v1/deals/categories", filterListCache);
  return envelope.data ?? [];
}

/** 표시 출처의 판매처 목록. 등록된 별칭은 백엔드에서 대표 이름으로 통합한다. */
export async function getDealShops(): Promise<string[]> {
  const envelope = await request<string[]>("/api/v1/deals/shops", filterListCache);
  return envelope.data ?? [];
}

/** GET /api/v1/deals/{id} — 핫딜 상세. */
export async function getDeal(id: number): Promise<DealDetail> {
  const envelope = await request<DealDetail>(`/api/v1/deals/${id}`);
  return envelope.data as DealDetail;
}

// ---- 출처 ----

/** GET /api/v1/sources — 출처 목록 + 표시 상태. */
export async function getSources(): Promise<SourceItem[]> {
  const envelope = await request<SourceItem[]>("/api/v1/sources");
  return envelope.data ?? [];
}

/** PATCH /api/v1/sources/{id}/visibility — 출처 표시/숨김. */
export async function updateSourceVisibility(id: number, visible: boolean): Promise<SourceItem> {
  const envelope = await request<SourceItem>(`/api/v1/sources/${id}/visibility`, {
    method: "PATCH",
    body: JSON.stringify({ visible }),
  });
  return envelope.data as SourceItem;
}

// ---- 키워드 ----

/** GET /api/v1/keywords — 키워드 목록(type 생략 시 전체). */
export async function getKeywords(type?: KeywordType): Promise<KeywordItem[]> {
  const query = type ? `?type=${type}` : "";
  const envelope = await request<KeywordItem[]>(`/api/v1/keywords${query}`);
  return envelope.data ?? [];
}

/** POST /api/v1/keywords — 키워드 등록. */
export async function createKeyword(input: CreateKeywordRequest): Promise<KeywordItem> {
  const envelope = await request<KeywordItem>("/api/v1/keywords", {
    method: "POST",
    body: JSON.stringify(input),
  });
  return envelope.data as KeywordItem;
}

/** DELETE /api/v1/keywords/{id} — 키워드 삭제. */
export async function deleteKeyword(id: number): Promise<void> {
  await request<void>(`/api/v1/keywords/${id}`, { method: "DELETE" });
}
