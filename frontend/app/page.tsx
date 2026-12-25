import { DealFeed } from "@/components/deal/DealFeed";
import { AppShell } from "@/components/layout/AppShell";
import { getDealCategories, getDealShops, getDeals, getSources, type DealListParams } from "@/lib/api";
import { ShopFilter } from "@/components/filter/ShopFilter";
import { CommunityFilter } from "@/components/source/CommunityFilter";
import { ActiveFilters } from "@/components/filter/ActiveFilters";
import type { DealCategory, DealSummary, PageMeta } from "@/lib/api-types";

const PAGE_SIZE = 20;

/**
 * 홈(딜 목록). 검색/카테고리 상태는 URL 쿼리(?q=, ?category=)가 SSOT다 —
 * 검색창/CategoryGrid는 URL만 바꾸고, 여기서 읽어 백엔드 SSR fetch에 반영한다.
 * 정렬은 최신순 고정(할인율순은 수집 딜에 정가가 없어 제외).
 * 첫 페이지만 SSR로 내려주고, 이후 페이지는 DealFeed의 "더 보기"가 이어 붙인다.
 */
export default async function Home({
  searchParams,
}: {
  searchParams: Promise<{ q?: string; category?: string; sourceId?: string | string[]; shopName?: string | string[]; interest?: string; hideEnded?: string }>;
}) {
  const { q, category, sourceId: sourceParam, shopName: shopParam, interest, hideEnded } = await searchParams;
  const values = sourceParam === undefined ? [] : Array.isArray(sourceParam) ? sourceParam : [sourceParam];
  const sourceId = [...new Set(values.filter((value) => /^[1-9]\d*$/.test(value))
    .map(Number).filter(Number.isSafeInteger))].sort((a, b) => a - b);
  const shopName = [...new Set(shopParam === undefined ? [] : Array.isArray(shopParam) ? shopParam : [shopParam])].sort();
  const listParams: DealListParams = { size: PAGE_SIZE, interestOnly: interest === "true", q, category, sourceId, shopName, hideEnded: hideEnded === "true" };
  const [sourceResult, shopResult] = await Promise.all([
    getSources().then((sources) => ({ sources, failed: false })).catch(() => ({ sources: [], failed: true })),
    getDealShops().then((shops) => ({ shops, failed: false })).catch(() => ({ shops: [], failed: true })),
  ]);

  let deals: DealSummary[] = [];
  let meta: PageMeta | null = null;
  let categories: DealCategory[] = [];
  let loadFailed = false;
  try {
    const [dealsResult, categoriesResult] = await Promise.all([
      getDeals(listParams),
      getDealCategories(),
    ]);
    deals = dealsResult.items;
    meta = dealsResult.meta;
    categories = categoriesResult;
  } catch (error) {
    // 백엔드 미기동 등 — 빈 데이터와 구분해 에러 상태로 렌더한다.
    loadFailed = true;
    console.error("딜 목록을 불러오지 못했습니다:", error);
  }

  return (
    <AppShell filters={<ShopFilter shops={shopResult.shops} selected={shopName} failed={shopResult.failed} />}>
      <details className="mb-4 rounded-xl border border-border bg-surface px-3 md:hidden">
        <summary className="min-h-11 cursor-pointer py-3 text-sm font-medium">
          쇼핑몰 · {shopName.length ? `${shopName.length}개 선택` : "전체"}
        </summary>
        {shopName.length > 0 && <p className="break-words pb-2 text-xs text-fg-muted">{shopName.join(" · ")}</p>}
        <div className="max-h-80 overflow-y-auto pb-3">
          <ShopFilter shops={shopResult.shops} selected={shopName} failed={shopResult.failed} />
        </div>
      </details>
      <DealFeed
        filters={<>
          <CommunityFilter sources={sourceResult.sources} selected={sourceId} failed={sourceResult.failed} />
          <ActiveFilters />
        </>}
        deals={deals}
        meta={meta}
        loadFailed={loadFailed}
        listParams={listParams}
        categories={categories}
        activeCategory={category}
      />
    </AppShell>
  );
}
