package com.pickdeal.collector.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.pickdeal.source.domain.Source;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NewDealDetailSupportTest {

    private final DealUpsertSupport upsertSupport = mock(DealUpsertSupport.class);
    private final NewDealDetailSupport support = new NewDealDetailSupport(upsertSupport);
    private final Source source = source();

    @Test
    @DisplayName("신규 Deal만 설정된 요청 수까지 상세 보강한다")
    void enrichesOnlyNewDealsWithinLimit() {
        targets(Set.of("existing"), Set.of());
        List<String> requested = new ArrayList<>();

        List<CollectedDeal> result = support.enrich(
                source,
                List.of(deal("existing"), deal("new-1"), deal("new-2"), deal("new-3")),
                2,
                item -> {
                    requested.add(item.externalId());
                    return item.withProductInfo("테스트몰", "https://shop.example.com/" + item.externalId());
                }
        );

        assertThat(requested).containsExactly("new-1", "new-2");
        assertThat(result).extracting(CollectedDeal::productUrl)
                .containsExactly(null, "https://shop.example.com/new-1", "https://shop.example.com/new-2", null);
    }

    @Test
    @DisplayName("상세 요청 실패는 해당 Deal의 목록 정보만 유지하고 다음 신규 Deal을 계속 처리한다")
    void isolatesDetailFailure() {
        targets(Set.of(), Set.of());
        List<CollectedDeal> result = support.enrich(
                source,
                List.of(deal("failed"), deal("succeeded")),
                2,
                item -> {
                    if ("failed".equals(item.externalId())) {
                        throw new IllegalStateException("detail unavailable");
                    }
                    return item.withProductInfo(null, "https://shop.example.com/succeeded");
                }
        );

        assertThat(result.get(0).productUrl()).isNull();
        assertThat(result.get(1).productUrl()).isEqualTo("https://shop.example.com/succeeded");
        assertThat(result).extracting(CollectedDeal::detail)
                .containsExactly(CollectedDeal.Detail.FAILED, CollectedDeal.Detail.SUCCEEDED);
    }

    @Test
    @DisplayName("신규 글을 먼저 요청하고 남은 요청만 상세를 확인하지 못한 기존 글에 쓴다")
    void spendsOnlyLeftoverRequestsOnPendingDeals() {
        targets(Set.of("pending-1", "done", "pending-2"), Set.of("pending-1", "pending-2"));
        List<String> requested = new ArrayList<>();
        List<CollectedDeal> deals = List.of(deal("pending-1"), deal("done"), deal("new-1"), deal("pending-2"), deal("new-2"));

        List<CollectedDeal> result = support.enrich(source, deals, 3, item -> {
            requested.add(item.externalId());
            return item;
        });

        assertThat(requested).containsExactly("new-1", "new-2", "pending-1");
        assertThat(result).extracting(CollectedDeal::externalId)
                .containsExactly("pending-1", "done", "new-1", "pending-2", "new-2");
        assertThat(result).extracting(CollectedDeal::detail).containsExactly(
                CollectedDeal.Detail.SUCCEEDED, CollectedDeal.Detail.NOT_REQUESTED, CollectedDeal.Detail.SUCCEEDED,
                CollectedDeal.Detail.NOT_REQUESTED, CollectedDeal.Detail.SUCCEEDED);
    }

    private void targets(Set<String> known, Set<String> pending) {
        given(upsertSupport.detailTargets(any(Source.class), anyList())).willReturn(new DetailTargets(known, pending));
    }

    private static Source source() {
        Source source = mock(Source.class);
        given(source.getId()).willReturn(1L);
        given(source.getCode()).willReturn("test-source");
        return source;
    }

    private static CollectedDeal deal(String externalId) {
        return new CollectedDeal(
                externalId, "https://source.example.com/" + externalId, "목록몰", externalId,
                null, null, null, null, false, null);
    }
}
