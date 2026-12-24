package com.pickdeal.collector.support;

import com.pickdeal.source.domain.Source;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 상세 정보를 제한적으로 보강하고, 실패는 목록 수집과 격리한다.
 * 신규 글을 먼저 요청하고, 상한이 남으면 이전에 상세를 확인하지 못한 글을 요청한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NewDealDetailSupport {

    private final DealUpsertSupport upsertSupport;

    public List<CollectedDeal> enrich(
            Source source,
            List<CollectedDeal> deals,
            int maxRequests,
            Function<CollectedDeal, CollectedDeal> detailEnricher
    ) {
        if (maxRequests <= 0) return List.copyOf(deals);
        return enrich(source.getCode(), upsertSupport.detailTargets(source, deals), deals, maxRequests, detailEnricher);
    }

    /** 대상 조회를 마친 수집기는 DB를 다시 조회하지 않고 상세를 요청한다. */
    public List<CollectedDeal> enrich(
            String sourceCode, DetailTargets targets, List<CollectedDeal> deals, int maxRequests,
            Function<CollectedDeal, CollectedDeal> detailEnricher) {
        Set<String> selected = Stream.concat(
                        deals.stream().filter(targets::isNew),
                        deals.stream().filter(targets::isPending))
                .map(CollectedDeal::externalId)
                .distinct()
                .limit(Math.max(0, maxRequests))
                .collect(Collectors.toSet());

        // 요청 순서도 선택 순서와 같게 신규 글을 먼저 처리한다. 차단되면 뒤의 요청이 실패할 수 있다.
        Map<String, CollectedDeal> results = new HashMap<>();
        Stream.concat(deals.stream().filter(targets::isNew), deals.stream().filter(targets::isPending))
                .filter(deal -> selected.contains(deal.externalId()))
                .forEach(deal -> results.computeIfAbsent(deal.externalId(),
                        ignored -> request(sourceCode, deal, detailEnricher)));

        return deals.stream().map(deal -> results.getOrDefault(deal.externalId(), deal)).toList();
    }

    private CollectedDeal request(
            String sourceCode, CollectedDeal deal, Function<CollectedDeal, CollectedDeal> detailEnricher) {
        try {
            CollectedDeal result = detailEnricher.apply(deal);
            return (result != null ? result : deal).withDetail(CollectedDeal.Detail.SUCCEEDED);
        } catch (RuntimeException e) {
            log.warn("딜 상세 수집 실패 [{}:{}] — 목록 정보만 저장", sourceCode, deal.externalId(), e);
            return deal.withDetail(CollectedDeal.Detail.FAILED);
        }
    }
}
