package com.pickdeal.collector.support;

import com.pickdeal.deal.application.DealGroupingService;
import com.pickdeal.deal.domain.Deal;
import com.pickdeal.deal.domain.DealMatchNormalizer;
import com.pickdeal.deal.domain.DealRepository;
import com.pickdeal.deal.domain.DealStatus;
import com.pickdeal.source.domain.Source;
import com.pickdeal.source.domain.SourceRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 출처와 무관한 저장 단계(persist)를 모은다. 중복은 (source, externalId) 유니크 제약과
 * 짝을 이루는 존재 조회로 차단하고, 기존 딜은 변동 가능한 값만 갱신한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DealUpsertSupport {

    private final SourceRepository sourceRepository;
    private final DealRepository dealRepository;
    private final DealGroupingService dealGroupingService;
    private final CollectorMetrics metrics;

    /** 출처가 없으면 등록하고 반환한다(첫 수집 시 자동 등록). */
    public Source findOrRegisterSource(String code, String name, String baseUrl) {
        return sourceRepository.findByCode(code)
                .orElseGet(() -> sourceRepository.save(new Source(name, baseUrl, code, true)));
    }

    /** 이 출처에서 이미 수집된 딜이 있는지 확인한다. 수집 실행 시작 시 한 번만 호출한다. */
    public boolean hasCollectedDeals(Source source) {
        return dealRepository.existsBySourceId(source.getId());
    }

    /** 외부 요청 전에 최초 수집 여부만 읽는다. 출처 등록은 저장 단계로 미룬다. */
    @Transactional(readOnly = true)
    public boolean hasCollectedDeals(String sourceCode) {
        return sourceRepository.findByCode(sourceCode).map(this::hasCollectedDeals).orElse(false);
    }

    /** 상세 요청 전에 필요한 기존 ID만 읽고, 엔티티나 트랜잭션을 HTTP 단계로 넘기지 않는다. */
    @Transactional(readOnly = true)
    public DetailTargets detailTargets(String sourceCode, List<CollectedDeal> deals) {
        return sourceRepository.findByCode(sourceCode)
                .map(source -> detailTargets(source, deals))
                .orElse(DetailTargets.NONE_KNOWN);
    }

    @Transactional(readOnly = true)
    public DetailTargets detailTargets(Source source, List<CollectedDeal> deals) {
        if (deals.isEmpty()) return DetailTargets.NONE_KNOWN;
        List<String> ids = deals.stream().map(CollectedDeal::externalId).distinct().toList();
        return new DetailTargets(
                Set.copyOf(dealRepository.findKnownExternalIds(source.getId(), ids)),
                Set.copyOf(dealRepository.findDetailPendingExternalIds(source.getId(), ids, Deal.MAX_DETAIL_ATTEMPTS)));
    }

    /** 외부 요청이 끝난 결과만 한 트랜잭션에서 출처 등록·최종 upsert·그룹화한다. */
    @Transactional
    public int upsertAll(String code, String name, String baseUrl, List<CollectedDeal> deals, OffsetDateTime now) {
        return upsertAll(findOrRegisterSource(code, name, baseUrl), deals, now);
    }

    /**
     * 수집 결과를 저장/갱신한다.
     *
     * @return 신규 저장된 딜 수
     */
    public int upsertAll(Source source, List<CollectedDeal> deals, OffsetDateTime now) {
        int saved = 0;
        int skipped = 0;
        for (CollectedDeal deal : deals) {
            CollectedDeal valid = validateLengths(source, deal);
            if (valid == null) {
                skipped++;
            } else if (upsert(source, valid, now)) {
                saved++;
            }
        }
        metrics.recordDeals(source.getCode(), saved, deals.size() - saved - skipped, skipped);
        logFieldCoverage(source, deals);
        return saved;
    }

    /** DB에 도달하기 전에 외부 문자열의 크기를 검사한다. URL은 잘라서 저장하지 않는다. */
    private CollectedDeal validateLengths(Source source, CollectedDeal deal) {
        if (!hasText(deal.externalId()) || deal.externalId().length() > 200
                || !hasText(deal.url()) || deal.url().length() > 1000
                || !hasText(deal.title())) {
            log.warn("수집 필수 필드가 부적합하여 항목을 건너뜀 [{}]", source.getCode());
            return null;
        }
        CollectedDeal valid = new CollectedDeal(deal.externalId(), deal.url(),
                boundedOptional(source, "shopName", deal.storeName(), 100), deal.title(), deal.price(),
                boundedOptional(source, "category", deal.category(), 50), deal.commentCount(),
                boundedOptional(source, "thumbnailUrl", deal.thumbnailUrl(), 1000),
                deal.ended(), deal.postedAt(),
                boundedOptional(source, "productUrl", deal.productUrl(), 2000), deal.currency(), deal.detail());
        if (valid.rawTitle().length() > 300) {
            log.warn("수집 제목이 저장 길이를 초과하여 항목을 건너뜀 [{}]", source.getCode());
            return null;
        }
        return valid;
    }

    private String boundedOptional(Source source, String field, String value, int maxLength) {
        if (value != null && value.length() > maxLength) {
            log.warn("수집 선택 필드가 저장 길이를 초과하여 제외 [{}:{}]", source.getCode(), field);
            return null;
        }
        return value;
    }

    /**
     * 필드별 확보율을 남긴다. 파서가 의존하는 선택자는 사이트 구조가 바뀌면 예외 없이
     * 조용히 null이 되므로(실제로 상품 URL이 0건이 된 적이 있다) 수치로 감시한다.
     */
    private void logFieldCoverage(Source source, List<CollectedDeal> deals) {
        if (deals.isEmpty()) {
            return;
        }
        int total = deals.size();
        long price = count(deals, deal -> deal.price() != null);
        long shop = count(deals, deal -> hasText(deal.storeName()));
        long productUrl = count(deals, deal -> hasText(deal.productUrl()));
        long thumbnail = count(deals, deal -> hasText(deal.thumbnailUrl()));
        long comments = count(deals, deal -> deal.commentCount() != null);
        log.info("수집 필드 확보율 [{}]: price={}/{} shop={}/{} productUrl={}/{} thumb={}/{} comments={}/{}",
                source.getCode(), price, total, shop, total, productUrl, total, thumbnail, total, comments, total);
        Map.of("price", price, "shop", shop, "productUrl", productUrl, "thumbnail", thumbnail, "comments", comments)
                .forEach((field, found) -> metrics.recordCoverage(source.getCode(), field, (double) found / total));
    }

    private long count(List<CollectedDeal> deals, Predicate<CollectedDeal> predicate) {
        return deals.stream().filter(predicate).count();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean upsert(Source source, CollectedDeal collected, OffsetDateTime now) {
        DealStatus status = Boolean.TRUE.equals(collected.ended()) ? DealStatus.EXPIRED : DealStatus.ACTIVE;
        return dealRepository.findBySourceIdAndExternalId(source.getId(), collected.externalId())
                .map(existing -> {
                    existing.updateFromRecollection(
                            collected.price(), collected.category(), collected.storeName(),
                            collected.productUrl(), collected.commentCount(),
                            collected.ended() == null ? existing.getStatus() : status);
                    if (collected.price() != null) {
                        existing.updateCurrency(collected.currency());
                    }
                    existing.markSeen(now);
                    if (collected.detail() == CollectedDeal.Detail.SUCCEEDED) {
                        existing.fillThumbnail(collected.thumbnailUrl());
                    }
                    existing.updateTitle(collected.rawTitle());
                    recordDetail(existing, collected, now);
                    existing.updateTitleNormHash(
                            DealMatchNormalizer.titleHash(existing.getTitle(), existing.getShopName(), existing.getPrice()));
                    dealGroupingService.groupIfMatched(existing);
                    return false;
                })
                .orElseGet(() -> {
                    Deal created = toDeal(source, collected, status, now);
                    recordDetail(created, collected, now);
                    Deal saved = dealRepository.save(created);
                    dealGroupingService.groupIfMatched(saved);
                    return true;
                });
    }

    /** 원격 수집기처럼 상품 URL을 이미 확인해 보낸 글도 상세를 확인한 것으로 본다. */
    private void recordDetail(Deal deal, CollectedDeal collected, OffsetDateTime now) {
        if (collected.detail() == CollectedDeal.Detail.FAILED) {
            deal.recordDetailFailure();
        } else if (collected.detail() == CollectedDeal.Detail.SUCCEEDED || hasText(collected.productUrl())) {
            deal.markDetailChecked(now);
        }
    }

    private Deal toDeal(Source source, CollectedDeal collected, DealStatus status, OffsetDateTime now) {
        return new Deal(
                source,
                collected.rawTitle(),
                null,
                collected.price(),
                null,
                null,
                collected.currency(),
                collected.category(),
                collected.storeName(),
                collected.commentCount(),
                collected.thumbnailUrl(),
                collected.url(),
                collected.productUrl(),
                collected.externalId(),
                DealMatchNormalizer.titleHash(collected.rawTitle(), collected.storeName(), collected.price()),
                status,
                // 게시 시각을 해석하지 못했으면 수집 시각으로 둔다
                collected.postedAt() != null ? collected.postedAt() : now,
                now
        );
    }
}
