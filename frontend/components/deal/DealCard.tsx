import { Flame, Layers2, MessageCircle } from "lucide-react";
import { DealThumbnail } from "@/components/deal/DealThumbnail";
import Link from "next/link";
import { formatPrice, formatRelativeTime, splitStoreFromTitle } from "@/lib/format";
import type { DealSummary } from "@/lib/api-types";

interface Props {
  deal: DealSummary;
  showThumbnail?: boolean;
  listHref?: string;
  onOpenDetail?: (dealId: number) => void;
  /** 이 브라우저에서 상세를 연 적이 있는 딜. 흐리게 표시만 하고 목록에서 숨기지 않는다. */
  read?: boolean;
}

function PriceText({ deal, ended }: { deal: DealSummary; ended: boolean }) {
  if (deal.price === null) {
    return <span className="text-xs text-fg-muted">가격 정보 없음</span>;
  }
  return (
    <span className={`font-sans text-lg font-bold tabular-nums ${ended ? "text-fg-muted" : "text-price"}`}>
      {deal.price === 0 ? "무료" : formatPrice(deal.price, deal.currency)}
    </span>
  );
}

/** 제목 → 가격 → 판매처·반응 순서로 읽는 목록 행. 그룹은 현재 필터 기준 출처 수를 표시한다. */
export function DealCard({ deal, showThumbnail = true, listHref = "/", onOpenDetail, read = false }: Props) {
  const returnParams = new URLSearchParams(listHref.split("?")[1]);
  if (onOpenDetail) returnParams.set("resume", String(deal.id));
  const returnTo = returnParams.size ? `/?${returnParams}` : "/";
  const detailHref = `/deals/${deal.id}?returnTo=${encodeURIComponent(returnTo)}`;
  const { store: titleStore, title } = splitStoreFromTitle(deal.title);
  const shopName = deal.shopName ?? titleStore;
  const ended = deal.status !== "ACTIVE";
  const statusLabel = deal.status === "SOLD_OUT" ? "품절" : deal.status === "EXPIRED" ? "종료" : deal.statusStale ? "상태 확인 안 됨" : null;
  const grouped = deal.sourceCount > 1;
  // 배포 전에 저장된 목록 복귀 스냅샷에는 필드가 없을 수 있다.
  const matchedKeywords = deal.matchedKeywords ?? [];

  return (
    <article data-deal-id={deal.id} className="@container scroll-mt-36 px-3 py-4 transition-colors hover:bg-surface/60 sm:scroll-mt-20 sm:px-4">
      <div className="flex items-start gap-3 sm:gap-4">
        {showThumbnail && (
          <Link href={detailHref} onNavigate={() => onOpenDetail?.(deal.id)} aria-label={`${title} 상세 보기`}
            className={`relative mt-1 size-16 shrink-0 overflow-hidden rounded-lg bg-surface-2 @min-[36rem]:size-20 ${read ? "opacity-60" : ""}`}>
            <DealThumbnail src={deal.thumbnailUrl} alt={title} />
          </Link>
        )}

        <div className="min-w-0 flex-1">
          <div className="min-w-0 space-y-1">
            <Link href={detailHref} onNavigate={() => onOpenDetail?.(deal.id)} title={title} data-detail-title
              className={`flex min-h-11 items-center text-[15px] font-medium leading-relaxed transition-colors hover:text-brand @min-[36rem]:text-base ${ended ? "text-fg-muted line-through" : read ? "text-fg-muted" : "text-fg"}`}>
              <span className="line-clamp-2 wrap-anywhere">{title}</span>
            </Link>

            <div className="flex min-w-0 flex-wrap items-baseline gap-x-2 gap-y-1">
              <PriceText deal={deal} ended={ended} />
              {deal.discountRate !== null && (
                <span className="text-xs font-semibold text-danger">-{deal.discountRate}%</span>
              )}
              {deal.originalPrice !== null && (
                <span className="font-sans text-xs text-fg-muted line-through tabular-nums">
                  {formatPrice(deal.originalPrice, deal.currency)}
                </span>
              )}
            </div>

            <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 text-xs text-fg-muted wrap-anywhere">
              {statusLabel && <span className="font-semibold">{statusLabel}</span>}
              {read && <span>읽음</span>}
              {deal.isHot && (
                <span className="inline-flex items-center gap-1 font-medium text-warning">
                  <Flame className="size-3" aria-hidden="true" />핫딜
                </span>
              )}
              {shopName && <span className="font-medium">{shopName}</span>}
              {!grouped && <span>{deal.sourceNames.join(" · ")}</span>}
              {deal.commentCount !== null && (
                <span className="inline-flex items-center gap-1" aria-label={`댓글 ${deal.commentCount}개`}>
                  <MessageCircle className="size-3" aria-hidden="true" />
                  <span className={!ended && deal.commentCount >= 20 ? "font-bold" : undefined}>
                    {deal.commentCount}
                  </span>
                </span>
              )}
              <span suppressHydrationWarning>{formatRelativeTime(deal.postedAt)}</span>
              {deal.freeShipping && <span>무료배송</span>}
              {deal.shippingNote && <span>{deal.shippingNote}</span>}
            </div>

            {matchedKeywords.length > 0 && (
              <ul aria-label="일치한 관심 키워드" className="flex min-w-0 flex-wrap gap-1 pt-0.5">
                {matchedKeywords.map((keyword) => (
                  <li key={keyword} title={keyword} className="max-w-full truncate rounded bg-surface-2 px-1.5 py-0.5 text-xs text-fg-muted">
                    #{keyword}
                  </li>
                ))}
              </ul>
            )}
          </div>

          {grouped && (
            <div className="mt-3 flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 border-s-2 border-brand ps-2 text-xs wrap-anywhere">
              <span className="inline-flex items-center gap-1.5 font-medium text-brand">
                <Layers2 className="size-3.5 shrink-0" aria-hidden="true" />
                출처 {deal.sourceCount}곳
              </span>
              <span className="text-fg-muted">{deal.sourceNames.join(" · ")}</span>
            </div>
          )}
        </div>
      </div>
    </article>
  );
}
