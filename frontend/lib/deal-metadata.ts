import type { Metadata } from "next";
import type { DealDetail } from "@/lib/api-types";
import { formatPrice, splitStoreFromTitle } from "@/lib/format";

type DealMetadataSource = Pick<DealDetail, "title" | "price" | "currency" | "shopName" | "sourceName" | "status">;

/** 상세 페이지의 브라우저 탭 제목과 링크 공유 정보. 썸네일은 출처가 외부 표시를 막을 수 있어 넣지 않는다. */
export function dealMetadata(deal: DealMetadataSource): Metadata {
  const { store, title: name } = splitStoreFromTitle(deal.title);
  const status = deal.status === "SOLD_OUT" ? "품절" : deal.status === "EXPIRED" ? "종료" : null;
  const price = deal.price === null ? null : deal.price === 0 ? "무료" : formatPrice(deal.price, deal.currency);
  const title = `${status ? `[${status}] ` : ""}${name} | PickDeal`;
  const description = [price, deal.shopName ?? store, `${deal.sourceName} 게시글`].filter(Boolean).join(" · ");
  return {
    title,
    description,
    openGraph: { title, description, siteName: "PickDeal", locale: "ko_KR", type: "website" },
  };
}
