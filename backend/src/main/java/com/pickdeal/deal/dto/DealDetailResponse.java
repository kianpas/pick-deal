package com.pickdeal.deal.dto;

import com.pickdeal.deal.domain.Deal;
import com.pickdeal.deal.domain.DealCategory;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;

public record DealDetailResponse(
        Long id,
        String title,
        String description,
        java.math.BigDecimal price,
        java.math.BigDecimal originalPrice,
        Integer discountRate,
        String currency,
        String category,
        String categoryCode,
        String categoryName,
        String shopName,
        Integer commentCount,
        String thumbnailUrl,
        String originalUrl,
        String productUrl,
        Long sourceId,
        String sourceName,
        Long groupId,
        int sourceCount,
        List<String> sourceNames,
        List<DealSourcePostResponse> sourcePosts,
        String externalId,
        OffsetDateTime postedAt,
        OffsetDateTime collectedAt,
        /** 출처 목록에서 마지막으로 확인한 시각. */
        OffsetDateTime lastSeenAt,
        String status,
        /** 진행 중이지만 오래 확인하지 못해 이미 끝났을 수 있는지. */
        boolean statusStale
) {

    public static DealDetailResponse from(Deal deal) {
        return from(deal, List.of(deal));
    }

    public static DealDetailResponse from(Deal deal, List<Deal> sourceDeals) {
        OffsetDateTime now = OffsetDateTime.now();
        return new DealDetailResponse(
                deal.getId(),
                deal.getTitle(),
                deal.getDescription(),
                deal.getPrice(),
                deal.getOriginalPrice(),
                deal.getDiscountRate(),
                deal.getCurrency(),
                deal.getCategory(),
                DealCategory.from(deal).name(),
                DealCategory.from(deal).label(),
                deal.getShopName(),
                deal.getCommentCount(),
                deal.getThumbnailUrl(),
                deal.getOriginalUrl(),
                deal.getProductUrl(),
                deal.getSource().getId(),
                deal.getSource().getName(),
                deal.getDealGroup() == null ? null : deal.getDealGroup().getId(),
                sourceDeals.size(),
                sourceDeals.stream()
                        .map(sourceDeal -> sourceDeal.getSource().getName())
                        .distinct()
                        .sorted()
                        .toList(),
                sourceDeals.stream()
                        .sorted(Comparator.comparing(Deal::getPostedAt).reversed())
                        .map(sourceDeal -> DealSourcePostResponse.from(sourceDeal, now))
                        .toList(),
                deal.getExternalId(),
                deal.getPostedAt(),
                deal.getCollectedAt(),
                deal.getLastSeenAt(),
                deal.getStatus().name(),
                deal.isStatusStale(now)
        );
    }
}
