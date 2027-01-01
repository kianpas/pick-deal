package com.pickdeal.deal.domain;

import com.pickdeal.common.domain.BaseTimeEntity;
import com.pickdeal.source.domain.Source;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;

/**
 * 핫딜 한 건. 수집/등록된 딜의 핵심 정보를 담는 애그리거트 루트.
 *
 * <p>{@code source}(수집 출처)당 {@code externalId}는 유일하다 — 동일 딜의 중복 수집을 막는다.
 * {@code category}는 현재 자유 문자열(출처가 준 값 또는 수동 입력)이며, 통합 분류 체계는 수집기 단계로 보류한다(docs/03 §2.1).
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(
        name = "deal",
        indexes = {
                @Index(name = "idx_deal_source_id", columnList = "source_id"),
                @Index(name = "idx_deal_posted_at", columnList = "posted_at"),
                @Index(name = "idx_deal_discount_rate", columnList = "discount_rate"),
                @Index(name = "idx_deal_status", columnList = "status"),
                @Index(name = "idx_deal_title_norm_hash", columnList = "title_norm_hash"),
                @Index(name = "idx_deal_group_id", columnList = "group_id"),
                @Index(name = "idx_deal_product_url", columnList = "product_url"),
                @Index(name = "idx_deal_price", columnList = "price")
        },
        uniqueConstraints = {
                // 같은 출처에서 같은 외부 ID의 딜은 한 번만 — 중복 수집 방지(docs/03 §2.3).
                @UniqueConstraint(name = "uk_deal_source_external_id", columnNames = {"source_id", "external_id"}),
                // 한 그룹에는 출처별 대표 게시글 하나만 연결한다. group_id null 행은 서로 충돌하지 않는다.
                @UniqueConstraint(name = "uk_deal_group_source", columnNames = {"group_id", "source_id"})
        }
)
public class Deal extends BaseTimeEntity {

    /** 목록에서 이 기간 넘게 확인하지 못한 진행 중 딜은 상태를 확신할 수 없는 것으로 본다. */
    public static final Duration STATUS_STALE_AFTER = Duration.ofDays(3);

    /** 상세 요청이 계속 실패하는 글이 요청 상한을 차지하지 않도록 제한하는 횟수. */
    public static final int MAX_DETAIL_ATTEMPTS = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 이 딜을 수집한 출처 사이트(커뮤니티/딜 사이트). 판매처(쇼핑몰)가 아니다. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_id", nullable = false, foreignKey = @ForeignKey(name = "fk_deals_source"))
    private Source source;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(columnDefinition = "text")
    private String description;

    /** 판매가. 가격 정보가 없을 수 있어 nullable. */
    @Column(precision = 21, scale = 2)
    private BigDecimal price;

    @Column(name = "original_price", precision = 21, scale = 2)
    private BigDecimal originalPrice;

    @Column(name = "discount_rate")
    private Integer discountRate;

    @Column(nullable = false, length = 8)
    private String currency;

    /** 자유 문자열 카테고리. 통합 분류는 미도입(docs/03 §2.1). */
    @Column(length = 50)
    private String category;

    /** 출처가 표시한 판매몰 이름 원문. 별도 Shop 모델·표준화는 아직 적용하지 않는다. */
    @Column(name = "shop_name", length = 100)
    private String shopName;

    /** 마지막 수집 시 원문 게시글 목록에서 확인한 댓글 수. 출처가 제공하지 않으면 nullable. */
    @Column(name = "comment_count")
    private Integer commentCount;

    @Column(name = "thumbnail_url", length = 1000)
    private String thumbnailUrl;

    /** 원문(출처 게시글) 링크. */
    @Column(name = "original_url", nullable = false, length = 1000)
    private String originalUrl;

    /** 판매몰 상품·기획전 링크. 상세에서 확인하지 못하면 nullable. */
    @Column(name = "product_url", length = 2000)
    private String productUrl;

    /** 출처 내 고유 식별자. {@code source}와 조합해 유일하다. */
    @Column(name = "external_id", nullable = false, length = 200)
    private String externalId;

    /** 제목 정규화 SHA-256 — 출처 간 동일 딜 후보 탐색용. */
    @Column(name = "title_norm_hash", length = 64)
    private String titleNormHash;

    /** 같은 상품·딜로 판정된 서로 다른 출처의 원본 Deal 그룹. 판정 전에는 nullable. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", foreignKey = @ForeignKey(name = "fk_deal_group"))
    private DealGroup dealGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DealStatus status;

    /** 출처에 게시된 시각. */
    @Column(name = "posted_at", nullable = false)
    private OffsetDateTime postedAt;

    /** PickDeal이 수집/등록한 시각. */
    @Column(name = "collected_at", nullable = false)
    private OffsetDateTime collectedAt;

    /** 출처 목록에서 마지막으로 확인한 시각. 이 시각까지의 상태만 확인됐다. */
    @Column(name = "last_seen_at")
    private OffsetDateTime lastSeenAt;

    /** 상세 페이지를 정상 확인한 시각. 확인하지 못했으면 null. */
    @Column(name = "detail_checked_at")
    private OffsetDateTime detailCheckedAt;

    /** 상세 요청 실패 횟수. */
    @ColumnDefault("0")
    @Column(name = "detail_attempts", nullable = false)
    private int detailAttempts;

    public Deal(
            Source source,
            String title,
            String description,
            Number price,
            Number originalPrice,
            Integer discountRate,
            String currency,
            String category,
            String shopName,
            Integer commentCount,
            String thumbnailUrl,
            String originalUrl,
            String productUrl,
            String externalId,
            String titleNormHash,
            DealStatus status,
            OffsetDateTime postedAt,
            OffsetDateTime collectedAt
    ) {
        this.source = source;
        this.title = title;
        this.description = description;
        this.price = price == null ? null : new BigDecimal(price.toString());
        this.originalPrice = originalPrice == null ? null : new BigDecimal(originalPrice.toString());
        this.discountRate = discountRate;
        this.currency = currency;
        this.category = category;
        this.shopName = shopName;
        this.commentCount = commentCount;
        this.thumbnailUrl = thumbnailUrl;
        this.originalUrl = originalUrl;
        this.productUrl = productUrl;
        this.externalId = externalId;
        this.titleNormHash = titleNormHash;
        this.status = status;
        this.postedAt = postedAt;
        this.collectedAt = collectedAt;
        this.lastSeenAt = collectedAt;
    }

    /** 컬럼 추가 전에 저장된 행은 최초 수집 시각을 마지막 확인 시각으로 본다. */
    public OffsetDateTime getLastSeenAt() {
        return lastSeenAt != null ? lastSeenAt : collectedAt;
    }

    public void markSeen(OffsetDateTime seenAt) {
        this.lastSeenAt = seenAt;
    }

    /** 진행 중으로 저장돼 있지만 오래 확인하지 못해 이미 끝났을 수 있는 딜. */
    public boolean isStatusStale(OffsetDateTime now) {
        return status == DealStatus.ACTIVE && getLastSeenAt().isBefore(now.minus(STATUS_STALE_AFTER));
    }

    public void markDetailChecked(OffsetDateTime checkedAt) {
        this.detailCheckedAt = checkedAt;
    }

    public void recordDetailFailure() {
        this.detailAttempts++;
    }

    /** 뒤늦게 확인한 상세로 비어 있는 썸네일만 채운다. 기존 썸네일은 유지한다. */
    public void fillThumbnail(String thumbnailUrl) {
        if (this.thumbnailUrl == null || this.thumbnailUrl.isBlank()) {
            this.thumbnailUrl = thumbnailUrl;
        }
    }

    /**
     * 작성자가 원문 제목을 고치면 따라간다. 임시 제목("1")으로 먼저 올리고 나중에 고치는 글이 있다.
     * 목록에서 잘린 제목은 저장된 제목과 앞부분이 같으면 같은 제목으로 보고 온전한 값을 유지한다.
     * 판매몰 말머리는 목록과 상세에서 다르게 확인될 수 있어 비교에서 제외한다.
     */
    public void updateTitle(String observed) {
        String current = withoutStorePrefix(title);
        String next = withoutStorePrefix(observed);
        boolean same = isTruncated(next) ? current.startsWith(withoutEllipsis(next)) : current.equals(next);
        if (!same) {
            this.title = observed;
        }
    }

    private static String withoutStorePrefix(String value) {
        return value.replaceFirst("^\\[[^\\]]+]\\s*(?=\\S)", "");
    }

    private static boolean isTruncated(String value) {
        return value.endsWith("…") || value.endsWith("...");
    }

    private static String withoutEllipsis(String value) {
        return value.substring(0, value.length() - (value.endsWith("…") ? 1 : 3)).stripTrailing();
    }

    /** 재수집 시 변동 가능한 값과 새로 확인된 판매몰 정보를 갱신한다. */
    public void updateFromRecollection(
            Number price,
            String category,
            String shopName,
            String productUrl,
            Integer commentCount,
            DealStatus status
    ) {
        if (price != null) {
            this.price = new BigDecimal(price.toString());
        }
        this.category = category;
        if (shopName != null && !shopName.isBlank()) {
            this.shopName = shopName;
        }
        if (productUrl != null && !productUrl.isBlank()) {
            this.productUrl = productUrl;
        }
        this.commentCount = commentCount;
        this.status = status;
    }

    public void updateTitleNormHash(String titleNormHash) {
        this.titleNormHash = titleNormHash;
    }

    /** 재수집 시 금액과 함께 통화를 갱신한다. */
    public void updateCurrency(String currency) {
        this.currency = currency;
    }

    public void joinGroup(DealGroup dealGroup) {
        if (this.dealGroup != null && this.dealGroup != dealGroup) {
            throw new IllegalStateException("Deal is already assigned to another group");
        }
        this.dealGroup = dealGroup;
    }
}
