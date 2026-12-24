package com.pickdeal.collector.support;

import java.util.Set;

/**
 * 이번 목록에서 상세를 요청할 글을 고르는 기준.
 *
 * @param knownIds 이미 저장된 외부 ID. 여기에 없으면 신규 글이다.
 * @param pendingIds 저장됐지만 상세를 확인하지 못했고 시도 횟수가 남은 외부 ID.
 */
public record DetailTargets(Set<String> knownIds, Set<String> pendingIds) {

    public static final DetailTargets NONE_KNOWN = new DetailTargets(Set.of(), Set.of());

    boolean isNew(CollectedDeal deal) {
        return !knownIds.contains(deal.externalId());
    }

    boolean isPending(CollectedDeal deal) {
        return pendingIds.contains(deal.externalId());
    }
}
