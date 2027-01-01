package com.pickdeal.collector.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickdeal.deal.domain.Deal;
import com.pickdeal.deal.domain.DealRepository;
import com.pickdeal.deal.domain.DealStatus;
import com.pickdeal.source.domain.Source;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class DealUpsertGroupingTest {

    @Test
    void oversizedFieldsDoNotPreventOtherDealsFromBeingSaved() {
        Source source = upsertSupport.findOrRegisterSource("length-test", "길이 검사", "https://example.com");
        var now = OffsetDateTime.now();
        var oversizedTitle = new CollectedDeal("bad", "https://example.com/1", null,
                "가".repeat(301), 1L, null, null, null, false, now);
        var oversizedOptional = new CollectedDeal("optional", "https://example.com/2", "몰".repeat(101),
                "정상 제목", 1L, "가".repeat(51), null, "x".repeat(1001), false, now,
                "https://example.com/" + "x".repeat(2000));
        int saved = upsertSupport.upsertAll(source, List.of(oversizedTitle, oversizedOptional, collected("ok")), now);
        dealRepository.flush();
        assertThat(saved).isEqualTo(2);
        assertThat(dealRepository.existsBySourceIdAndExternalId(source.getId(), "bad")).isFalse();
        Deal optional = dealRepository.findBySourceIdAndExternalId(source.getId(), "optional").orElseThrow();
        assertThat(optional.getProductUrl()).isNull();
        assertThat(optional.getShopName()).isNull();
        assertThat(optional.getCategory()).isNull();
        assertThat(optional.getThumbnailUrl()).isNull();
    }

    @Test
    void oversizedRequiredLinksAndComposedTitlesAreSkipped() {
        Source source = upsertSupport.findOrRegisterSource("required-length", "필수 길이 검사", "https://example.com");
        var now = OffsetDateTime.now();
        var longId = new CollectedDeal("x".repeat(201), "https://example.com", null, "제목", 1L, null, null, null, false, now);
        var longUrl = new CollectedDeal("url", "x".repeat(1001), null, "제목", 1L, null, null, null, false, now);
        var longComposedTitle = new CollectedDeal("title", "https://example.com", "몰", "가".repeat(300), 1L, null, null, null, false, now);
        assertThat(upsertSupport.upsertAll(source, List.of(longId, longUrl, longComposedTitle), now)).isZero();
        dealRepository.flush();
    }

    @Autowired
    private DealUpsertSupport upsertSupport;

    @Autowired
    private DealRepository dealRepository;

    @Test
    @DisplayName("수집 저장 경로에서 다른 출처의 강한 일치 Deal을 자동 그룹화한다")
    void groupsNewDealsDuringUpsert() {
        Source firstSource = upsertSupport.findOrRegisterSource(
                "upsert-group-a", "Upsert 그룹 A", "https://upsert-a.example.com");
        Source secondSource = upsertSupport.findOrRegisterSource(
                "upsert-group-b", "Upsert 그룹 B", "https://upsert-b.example.com");
        OffsetDateTime now = OffsetDateTime.now();

        upsertSupport.upsertAll(firstSource, List.of(collected("a-1")), now);
        upsertSupport.upsertAll(secondSource, List.of(collected("b-1")), now);

        Deal first = dealRepository.findBySourceIdAndExternalId(firstSource.getId(), "a-1").orElseThrow();
        Deal second = dealRepository.findBySourceIdAndExternalId(secondSource.getId(), "b-1").orElseThrow();
        assertThat(first.getTitleNormHash()).isNotNull();
        assertThat(second.getDealGroup()).isSameAs(first.getDealGroup()).isNotNull();
    }

    @Test
    @DisplayName("한쪽만 재수집해도 같은 가격의 기존 글을 현재 규칙으로 검증해 그룹화한다")
    void backfillsMatchKeyOnRecollection() {
        Source firstSource = upsertSupport.findOrRegisterSource(
                "backfill-group-a", "Backfill 그룹 A", "https://backfill-a.example.com");
        Source secondSource = upsertSupport.findOrRegisterSource(
                "backfill-group-b", "Backfill 그룹 B", "https://backfill-b.example.com");
        OffsetDateTime now = OffsetDateTime.now();
        Deal first = dealRepository.save(legacyDeal(firstSource, "legacy-a", now));
        Deal second = dealRepository.save(legacyDeal(secondSource, "legacy-b", now));

        upsertSupport.upsertAll(firstSource, List.of(collected("legacy-a")), now.plusMinutes(1));
        assertThat(first.getTitleNormHash()).isNotNull();
        assertThat(first.getDealGroup()).isNotNull().isSameAs(second.getDealGroup());

        upsertSupport.upsertAll(secondSource, List.of(collected("legacy-b")), now.plusMinutes(1));
        assertThat(second.getTitleNormHash()).isNotNull();
        assertThat(second.getDealGroup()).isSameAs(first.getDealGroup()).isNotNull();
    }

    @Test
    @DisplayName("뒤늦은 상세는 잘린 제목과 빈 썸네일을 채우고 기존 썸네일은 덮어쓰지 않는다")
    void lateDetailFillsOnlyMissingValues() {
        Source source = upsertSupport.findOrRegisterSource("late-detail", "늦은 상세", "https://late.example.com");
        var now = OffsetDateTime.now();
        upsertSupport.upsertAll(source, List.of(
                late("cut", "보조배터리 20000mAh 고속…", null), late("full", "온전한 제목", "https://img.example.com/old.jpg"),
                late("other", "앞부분이 다른 제목…", null)), now);
        assertThat(upsertSupport.detailTargets(source, List.of(late("cut", "x", null))).pendingIds()).containsExactly("cut");

        var later = now.plusHours(1);
        upsertSupport.upsertAll(source, List.of(
                late("cut", "보조배터리 20000mAh 고속충전 (무배)", "https://img.example.com/new.jpg").withDetail(CollectedDeal.Detail.SUCCEEDED),
                late("full", "바뀐 제목", "https://img.example.com/new.jpg").withDetail(CollectedDeal.Detail.SUCCEEDED),
                late("other", "관계없는 제목", null).withDetail(CollectedDeal.Detail.SUCCEEDED)), later);

        Deal cut = dealRepository.findBySourceIdAndExternalId(source.getId(), "cut").orElseThrow();
        Deal full = dealRepository.findBySourceIdAndExternalId(source.getId(), "full").orElseThrow();
        Deal other = dealRepository.findBySourceIdAndExternalId(source.getId(), "other").orElseThrow();
        assertThat(cut.getTitle()).isEqualTo("[쿠팡] 보조배터리 20000mAh 고속충전 (무배)");
        assertThat(cut.getThumbnailUrl()).isEqualTo("https://img.example.com/new.jpg");
        assertThat(cut.getCollectedAt()).isEqualTo(now);
        assertThat(cut.getLastSeenAt()).isEqualTo(later);
        assertThat(full.getTitle()).isEqualTo("[쿠팡] 바뀐 제목");
        assertThat(full.getThumbnailUrl()).isEqualTo("https://img.example.com/old.jpg");
        assertThat(other.getTitle()).isEqualTo("[쿠팡] 관계없는 제목");
        dealRepository.flush();
        // 상품 링크가 없는 글도 상세를 정상 확인했으면 다시 요청하지 않는다.
        assertThat(upsertSupport.detailTargets(source, List.of(late("cut", "x", null), late("other", "x", null))).pendingIds()).isEmpty();
    }

    @Test
    @DisplayName("원문 제목이 바뀌면 재수집에서 따라가고 잘린 목록 제목으로 온전한 제목을 덮어쓰지 않는다")
    void followsEditedTitleWithoutLosingFullTitle() {
        Source source = upsertSupport.findOrRegisterSource("edited-title", "제목 수정", "https://edited.example.com");
        var now = OffsetDateTime.now();
        upsertSupport.upsertAll(source, List.of(late("edit", "1", null)), now);
        Deal deal = dealRepository.findBySourceIdAndExternalId(source.getId(), "edit").orElseThrow();
        String placeholderHash = deal.getTitleNormHash();

        upsertSupport.upsertAll(source, List.of(late("edit", "스팀 테스트 게임 30% 할인 이벤트", null)), now.plusMinutes(20));
        assertThat(deal.getTitle()).isEqualTo("[쿠팡] 스팀 테스트 게임 30% 할인 이벤트");
        assertThat(deal.getTitleNormHash()).isNotEqualTo(placeholderHash);

        upsertSupport.upsertAll(source, List.of(late("edit", "스팀 테스트 게임 30%…", null)), now.plusMinutes(40));
        assertThat(deal.getTitle()).isEqualTo("[쿠팡] 스팀 테스트 게임 30% 할인 이벤트");

        // 상세에서만 판매몰을 확인한 글은 말머리 차이로 제목이 바뀌지 않는다.
        upsertSupport.upsertAll(source, List.of(new CollectedDeal("edit", "https://late.example.com/edit", null,
                "스팀 테스트 게임 30% 할인 이벤트", 1_000L, null, null, null, false, now)), now.plusMinutes(60));
        assertThat(deal.getTitle()).isEqualTo("[쿠팡] 스팀 테스트 게임 30% 할인 이벤트");
    }

    private static CollectedDeal late(String id, String title, String thumbnail) {
        return new CollectedDeal(id, "https://late.example.com/" + id, "쿠팡", title, 1_000L, null, null,
                thumbnail, false, OffsetDateTime.now());
    }

    private static CollectedDeal collected(String externalId) {
        return new CollectedDeal(
                externalId,
                "https://source.example.com/deals/" + externalId,
                "쿠팡",
                "삼성 SSD 1TB",
                99_000L,
                "PC/하드웨어",
                null,
                null,
                false,
                OffsetDateTime.now()
        );
    }

    private static Deal legacyDeal(Source source, String externalId, OffsetDateTime now) {
        return new Deal(
                source,
                "[쿠팡] 삼성 SSD 1TB",
                null,
                99_000L,
                null,
                null,
                "KRW",
                "PC/하드웨어",
                "쿠팡",
                null,
                null,
                source.getBaseUrl() + "/deals/" + externalId,
                null,
                externalId,
                null,
                DealStatus.ACTIVE,
                now,
                now
        );
    }
}
