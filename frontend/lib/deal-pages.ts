import type { DealSummary } from "@/lib/api-types";

/** 같은 그룹은 필터·수집 시점에 따라 대표 딜 ID가 달라질 수 있어 그룹 ID를 우선한다. */
function cardKey(deal: Pick<DealSummary, "id" | "groupId">): string {
  return deal.groupId === null ? `d:${deal.id}` : `g:${deal.groupId}`;
}

/**
 * 이미 표시한 목록 뒤에 붙일 새 카드만 고른다.
 * 다음 페이지를 받는 사이 새 딜이 수집되면 offset이 밀려 같은 카드가 다시 올 수 있다.
 */
export function newDeals(shown: DealSummary[], incoming: DealSummary[]): DealSummary[] {
  const ids = new Set(shown.map((deal) => deal.id));
  const keys = new Set(shown.map(cardKey));
  return incoming.filter((deal) => {
    if (ids.has(deal.id) || keys.has(cardKey(deal))) return false;
    ids.add(deal.id);
    keys.add(cardKey(deal));
    return true;
  });
}
