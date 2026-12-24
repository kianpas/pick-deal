package com.pickdeal.collector.support;

import java.time.OffsetDateTime;
import java.math.BigDecimal;

/**
 * 출처별 파싱 결과를 표준 형태로 정규화한 딜 1건 (파이프라인의 normalize 산출물).
 * 출처마다 없는 정보가 있어(예: 루리웹은 썸네일 없음) 대부분 필드가 nullable이다.
 *
 * @param postedAt 게시 시각. 해석 불가하면 null — 저장 시 수집 시각으로 대체된다.
 * @param ended 종료 여부. null이면 미확인으로 기존 상태를 보존하고 신규는 ACTIVE로 시작한다.
 * @param detail 이번 실행에서 상세 페이지를 요청한 결과. 실패한 글은 다음 실행에서 제한적으로 다시 시도한다.
 */
public record CollectedDeal(
        String externalId,
        String url,
        String storeName,
        String title,
        BigDecimal price,
        String category,
        Integer commentCount,
        String thumbnailUrl,
        Boolean ended,
        OffsetDateTime postedAt,
        String productUrl,
        String currency,
        Detail detail
) {
    public enum Detail { NOT_REQUESTED, SUCCEEDED, FAILED }

    public CollectedDeal {
        currency = currency == null ? "KRW" : currency;
        detail = detail == null ? Detail.NOT_REQUESTED : detail;
    }

    public CollectedDeal(String externalId, String url, String storeName, String title, BigDecimal price,
            String category, Integer commentCount, String thumbnailUrl, Boolean ended,
            OffsetDateTime postedAt, String productUrl, String currency) {
        this(externalId, url, storeName, title, price, category, commentCount,
                thumbnailUrl, ended, postedAt, productUrl, currency, Detail.NOT_REQUESTED);
    }

    public CollectedDeal(String externalId, String url, String storeName, String title, Number price,
            String category, Integer commentCount, String thumbnailUrl, Boolean ended,
            OffsetDateTime postedAt, String productUrl) {
        this(externalId, url, storeName, title, price == null ? null : new BigDecimal(price.toString()),
                category, commentCount, thumbnailUrl, ended, postedAt, productUrl, "KRW");
    }

    public CollectedDeal(
            String externalId,
            String url,
            String storeName,
            String title,
            Number price,
            String category,
            Integer commentCount,
            String thumbnailUrl,
            boolean ended,
            OffsetDateTime postedAt
    ) {
        this(externalId, url, storeName, title, price, category, commentCount,
                thumbnailUrl, ended, postedAt, null);
    }

    /** 출처에 게시된 원문 제목("[판매처] 상품명"). 판매처가 없으면 제목 그대로. */
    public String rawTitle() {
        return storeName != null ? "[" + storeName + "] " + title : title;
    }

    /** 상세 페이지에서 확인한 판매몰 이름·상품 URL을 반영한 새 값. */
    public CollectedDeal withProductInfo(String detailShopName, String detailProductUrl) {
        String resolvedShopName = detailShopName != null && !detailShopName.isBlank()
                ? detailShopName.trim()
                : storeName;
        return new CollectedDeal(
                externalId, url, resolvedShopName, title, price, category, commentCount,
                thumbnailUrl, ended, postedAt, detailProductUrl, currency, detail);
    }

    /** 상세 요청 결과를 표시한 새 값. */
    public CollectedDeal withDetail(Detail result) {
        return new CollectedDeal(
                externalId, url, storeName, title, price, category, commentCount,
                thumbnailUrl, ended, postedAt, productUrl, currency, result);
    }
}
