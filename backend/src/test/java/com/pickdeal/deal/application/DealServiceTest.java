package com.pickdeal.deal.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickdeal.deal.domain.Deal;
import com.pickdeal.deal.domain.DealGroup;
import com.pickdeal.deal.domain.DealGroupRepository;
import com.pickdeal.deal.domain.DealRepository;
import com.pickdeal.deal.domain.DealStatus;
import com.pickdeal.deal.dto.DealSummaryResponse;
import com.pickdeal.keyword.domain.KeywordRepository;
import com.pickdeal.keyword.domain.Keyword;
import com.pickdeal.keyword.domain.KeywordType;
import com.pickdeal.source.domain.Source;
import com.pickdeal.source.domain.SourceRepository;
import com.pickdeal.source.domain.SourceVisibility;
import com.pickdeal.source.domain.SourceVisibilityRepository;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class DealServiceTest {

    @Test
    void searchRequiresAllWhitespaceSeparatedTermsInOnePost() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("검색출처", "https://search.example", "search-terms", true));
        Deal matched = saveSearchDeal(source, "search-1", "로지텍 G304 무선", "게이밍 Mouse 할인");
        saveSearchDeal(source, "search-2", "로지텍 키보드", null);
        saveSearchDeal(source, "search-3", "다른 브랜드 Mouse", null);

        var result = dealService.findDeals(0, 20, "latest", List.of(source.getId()), null,
                "  로지텍\tMOUSE\n로지텍  ", null, false);
        assertThat(result.items()).extracting(DealSummaryResponse::id).containsExactly(matched.getId());
        assertThat(result.meta().totalElements()).isEqualTo(1);
    }

    @Test
    void searchDoesNotCombineTermsAcrossGroupMembers() {
        keywordRepository.deleteAll();
        Source firstSource = sourceRepository.save(new Source("검색그룹A", "https://search-a.example", "search-group-a", true));
        Source secondSource = sourceRepository.save(new Source("검색그룹B", "https://search-b.example", "search-group-b", true));
        Deal first = saveSearchDeal(firstSource, "search-group-1", "로지텍 키보드", null);
        Deal second = saveSearchDeal(secondSource, "search-group-2", "다른 브랜드 마우스", null);
        joinGroup(first, second);
        List<Long> sourceIds = List.of(firstSource.getId(), secondSource.getId());

        assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, "로지텍 마우스", null, false).items()).isEmpty();
        assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, "마우스", null, false).items()).hasSize(1);
    }

    @Test
    void blankAndSingleTermSearchRemainCompatible() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("빈검색", "https://blank-search.example", "search-blank", true));
        Deal matched = saveSearchDeal(source, "search-blank-1", "로지텍 G304 무선 마우스", null);
        saveSearchDeal(source, "search-blank-2", "다른 상품", null);
        List<Long> sourceIds = List.of(source.getId());
        assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, null, null, false).items()).hasSize(2);
        for (String query : List.of("", " \t\n", "\u00a0\u3000")) {
            assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, query, null, false).items()).hasSize(2);
        }
        assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, "g304", null, false).items())
                .extracting(DealSummaryResponse::id).containsExactly(matched.getId());
        assertThat(dealService.findDeals(0, 20, "latest", sourceIds, null, "마우스\u3000로지텍", null, false).items()).hasSize(1);
    }

    @Test
    void multiWordInterestAndExcludeKeywordsKeepLiteralMatching() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("키워드검색", "https://keyword-search.example", "search-keyword", true));
        saveSearchDeal(source, "search-keyword-1", "로지텍 G304 무선 마우스", null);
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.INTEREST, "로지텍 마우스"));
        assertThat(dealService.findDeals(0, 20, "latest", List.of(source.getId()), null, "로지텍 마우스", null, false).items()).isEmpty();
        keywordRepository.deleteAll();
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.EXCLUDE, "로지텍 마우스"));
        assertThat(dealService.findDeals(0, 20, "latest", List.of(source.getId()), null, "로지텍 마우스", null, false).items()).hasSize(1);
    }

    @Test
    @DisplayName("목록 카드에 그룹 구성원 전체에서 포함된 관심 키워드를 대소문자 구분 없이 반환한다")
    void summaryListsInterestKeywordsMatchedByAnyGroupMember() {
        keywordRepository.deleteAll();
        Source first = sourceRepository.save(new Source("키워드표시A", "https://matched-a.example", "matched-a", true));
        Source second = sourceRepository.save(new Source("키워드표시B", "https://matched-b.example", "matched-b", true));
        Deal representative = saveSearchDeal(first, "matched-1", "삼성 SSD 1TB", null);
        Deal member = saveSearchDeal(second, "matched-2", "삼성 1TB", "무선 마우스 증정");
        Deal single = saveSearchDeal(first, "matched-3", "로지텍 마우스", null);
        DealGroup group = dealGroupRepository.save(new DealGroup(representative));
        representative.joinGroup(group);
        member.joinGroup(group);
        dealRepository.flush();
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.INTEREST, "ssd"));
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.INTEREST, "마우스"));
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.INTEREST, "키보드"));

        List<DealSummaryResponse> items = dealService.findDeals(0, 20, "latest",
                List.of(first.getId(), second.getId()), null, null, null, false).items();

        assertThat(items).hasSize(2);
        assertThat(items).filteredOn(item -> group.getId().equals(item.groupId())).singleElement()
                .satisfies(item -> assertThat(item.matchedKeywords()).containsExactlyInAnyOrder("ssd", "마우스"));
        assertThat(items).filteredOn(item -> item.id().equals(single.getId())).singleElement()
                .satisfies(item -> assertThat(item.matchedKeywords()).containsExactly("마우스"));
    }

    @Test
    @DisplayName("관심 키워드가 없으면 matchedKeywords는 빈 목록이다")
    void summaryHasNoMatchedKeywordsWithoutInterestKeywords() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("키워드없음", "https://no-keyword.example", "no-keyword", true));
        saveSearchDeal(source, "no-keyword-1", "삼성 SSD", null);

        assertThat(dealService.findDeals(0, 20, "latest", List.of(source.getId()), null, null, null, false).items())
                .singleElement().satisfies(item -> assertThat(item.matchedKeywords()).isEmpty());
    }

    @Test
    void interestTabsSeparateFilteringFromHighlighting() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("관심탭", "https://tabs.example", "tabs", true));
        var ids = List.of(source.getId());
        saveSearchDeal(source, "other", "모니터", null);
        assertThat(dealService.findDeals(0, 20, "latest", ids, null, null, null, false, true).items()).isEmpty();
        assertThat(dealService.interestUpdates(0).configured()).isFalse();
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.INTEREST, "testSSD"));
        keywordRepository.save(new Keyword(DEFAULT_USER_ID, KeywordType.EXCLUDE, "중고"));
        Deal match = saveSearchDeal(source, "hit", "testssd", null);
        saveSearchDeal(source, "excluded", "중고 testssd", null);
        for (String sort : List.of("latest", "discount")) {
            var all = dealService.findDeals(0, 20, sort, ids, null, null, null, false, false);
            assertThat(all.items()).hasSize(2);
            assertThat(all.items()).anyMatch(item -> item.matchedKeywords().contains("testSSD"));
            assertThat(dealService.findDeals(0, 20, sort, ids, null, null, null, false, true).items())
                    .extracting(DealSummaryResponse::id).containsExactly(match.getId());
        }
        var updates = dealService.interestUpdates(0);
        assertThat(updates.count()).isEqualTo(1);
        assertThat(dealService.interestUpdates(updates.cursor()).count()).isZero();
    }

    private Deal saveSearchDeal(Source source, String externalId, String title, String description) {
        OffsetDateTime now = OffsetDateTime.now();
        return dealRepository.save(new Deal(source, title, description, 1000L, null, null, "KRW",
                "기타", null, null, null, "https://search.example/" + externalId, null, externalId,
                null, DealStatus.ACTIVE, now, now));
    }

    @Test
    void largePageReturnsEmptyPageWithoutOverflow() {
        assertThat(dealService.findDeals(107374183, 20, "latest", null, null, null, null, false).items()).isEmpty();
        var result = dealService.findDeals(Integer.MAX_VALUE, 100, "latest", null, null, null, null, false);
        assertThat(result.items()).isEmpty();
        assertThat(result.meta().hasNext()).isFalse();
    }

    private static final Long DEFAULT_USER_ID = 1L;

    @Autowired
    private DealService dealService;

    @Autowired
    private DealRepository dealRepository;

    @Autowired
    private DealGroupRepository dealGroupRepository;

    @Autowired
    private SourceRepository sourceRepository;

    @Autowired
    private SourceVisibilityRepository sourceVisibilityRepository;

    @Autowired
    private KeywordRepository keywordRepository;

    @Test
    void categoriesUseCodesAndIncludeEndedButExcludeHidden() {
        keywordRepository.deleteAll();
        dealRepository.deleteAll();
        Source source = sourceRepository.save(new Source("분류출처", "https://cat.example", "cat-test", true));
        saveDeal(source, "cat-1", "PC/하드웨어", DealStatus.ACTIVE);
        saveDeal(source, "cat-2", "식품/건강", DealStatus.EXPIRED);
        saveDeal(source, "cat-3", null, DealStatus.ACTIVE);
        saveDeal(source, "cat-4", "식품", DealStatus.ACTIVE);
        Source hidden = sourceRepository.save(new Source("숨김분류", "https://hidden.example", "cat-hidden", true));
        sourceVisibilityRepository.save(new SourceVisibility(1L, hidden, false));
        saveDeal(hidden, "cat-5", "의류", DealStatus.ACTIVE);
        assertThat(dealService.findCategories()).extracting(c -> c.code()).containsExactly("PC", "FOOD", "ETC");
        assertThat(dealService.findDeals(0, 20, "latest", null, "FOOD", null, null, false).items()).hasSize(2);
    }

    @Test
    void categoriesApplySourceSpecificMappingAndExcludeInactiveSources() {
        keywordRepository.deleteAll();
        dealRepository.deleteAll();
        // 같은 원본 분류라도 출처 규칙에 따라 다른 표준 카테고리가 된다(쿨엔조이 "PC관련" → PC, 그 외 → 기타).
        Source coolenjoy = sourceRepository.findByCode("coolenjoy")
                .orElseGet(() -> sourceRepository.save(new Source("쿨엔조이", "https://coolenjoy.net", "coolenjoy", true)));
        Source other = sourceRepository.save(new Source("분류규칙", "https://rule.example", "cat-rule", true));
        saveDeal(coolenjoy, "rule-1", "PC관련", DealStatus.ACTIVE);
        saveDeal(other, "rule-2", "PC관련", DealStatus.ACTIVE);
        Source inactive = sourceRepository.save(new Source("비활성분류", "https://inactive.example", "cat-inactive", false));
        saveDeal(inactive, "rule-3", "의류", DealStatus.ACTIVE);
        assertThat(dealService.findCategories()).extracting(c -> c.code()).containsExactly("PC", "ETC");
    }

    @Test
    void categoryFilterMatchesGroupMemberAndPreservesStoredCategory() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("분류그룹", "https://group-cat.example", "category-group", true));
        Source other = sourceRepository.save(new Source("분류그룹B", "https://group-cat-b.example", "category-group-b", true));
        Deal first = saveDeal(source, "category-group-1", "PC/하드웨어", DealStatus.ACTIVE);
        Deal second = saveDeal(other, "category-group-2", "식품/건강", DealStatus.ACTIVE);
        joinGroup(first, second);
        var result = dealService.findDeals(0, 20, "latest", List.of(source.getId(), other.getId()), "FOOD", null, null, false);
        assertThat(result.meta().totalElements()).isEqualTo(1);
        assertThat(result.items().get(0).categoryCode()).isEqualTo("PC");
        var detail = dealService.findDeal(second.getId());
        assertThat(detail.category()).isEqualTo("식품/건강");
        assertThat(detail.categoryCode()).isEqualTo("FOOD");
        assertThat(detail.categoryName()).isEqualTo("식품/건강");
        assertThat(second.getCategory()).isEqualTo("식품/건강");
    }

    @Test
    @DisplayName("목록은 종료/품절 딜도 상태와 함께 포함한다 (조용히 숨기지 않음)")
    void findDealsIncludesEndedDeals() {
        keywordRepository.deleteAll(); // 시드 관심 키워드가 테스트 딜을 거르지 않도록 비운다

        Source source = sourceRepository.save(new Source("종료테스트출처", "https://ended.example.com", "ended-test", true));
        saveDeal(source, "ended-1", "기타", DealStatus.ACTIVE);
        saveDeal(source, "ended-2", "기타", DealStatus.EXPIRED);
        saveDeal(source, "ended-3", "기타", DealStatus.SOLD_OUT);

        List<DealSummaryResponse> items =
                dealService.findDeals(0, 50, "latest", List.of(source.getId()), null, null, null, false).items();

        assertThat(items).hasSize(3);
        assertThat(items).extracting(DealSummaryResponse::status)
                .containsExactlyInAnyOrder("ACTIVE", "EXPIRED", "SOLD_OUT");
    }

    @Test
    @DisplayName("목록과 상세 응답은 출처 게시글의 댓글 수를 그대로 제공한다")
    void responsesExposeSourcePostCommentCount() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(new Source("댓글테스트출처", "https://comments.example.com", "comments-test", true));
        Deal saved = saveDeal(source, "comments-1", "기타", DealStatus.ACTIVE, 7);

        DealSummaryResponse summary = dealService
                .findDeals(0, 20, "latest", List.of(source.getId()), null, null, null, false)
                .items().get(0);

        assertThat(summary.commentCount()).isEqualTo(7);
        assertThat(dealService.findDeal(saved.getId()).commentCount()).isEqualTo(7);
    }

    @Test
    @DisplayName("목록은 판매몰 이름을, 상세는 원문과 상품 URL을 함께 제공한다")
    void responsesExposeShopAndBothLinks() {
        keywordRepository.deleteAll();
        Source source = sourceRepository.save(
                new Source("링크테스트출처", "https://source.example.com", "links-test", true));
        OffsetDateTime now = OffsetDateTime.now();
        Deal saved = dealRepository.save(new Deal(
                source, "[테스트몰] 링크 테스트 딜", null, 1000L, null, null, "KRW",
                "기타", "테스트몰", null, null,
                "https://source.example.com/deals/1", "https://shop.example.com/products/1",
                "links-1", null, DealStatus.ACTIVE, now, now
        ));

        DealSummaryResponse summary = dealService
                .findDeals(0, 20, "latest", List.of(source.getId()), null, null, null, false)
                .items().get(0);

        assertThat(summary.shopName()).isEqualTo("테스트몰");
        assertThat(dealService.findDeal(saved.getId()))
                .satisfies(detail -> {
                    assertThat(detail.shopName()).isEqualTo("테스트몰");
                    assertThat(detail.originalUrl()).isEqualTo("https://source.example.com/deals/1");
                    assertThat(detail.productUrl()).isEqualTo("https://shop.example.com/products/1");
                });
    }

    @Test
    @DisplayName("같은 그룹의 교차 출처 딜은 목록 한 건으로 접고 그룹 단위로 페이지 수를 계산한다")
    void findDealsCollapsesCrossSourceGroupBeforePagination() {
        keywordRepository.deleteAll();
        Source firstSource = sourceRepository.save(
                new Source("그룹출처A", "https://group-a.example.com", "group-list-a", true));
        Source secondSource = sourceRepository.save(
                new Source("그룹출처B", "https://group-b.example.com", "group-list-b", true));
        Deal first = saveDeal(firstSource, "group-list-1", "기타", DealStatus.ACTIVE, 3);
        Deal second = saveDeal(secondSource, "group-list-2", "기타", DealStatus.EXPIRED, 9);
        joinGroup(first, second);

        var response = dealService.findDeals(
                0, 1, "latest", List.of(firstSource.getId(), secondSource.getId()), null, null, null, false);

        assertThat(response.items()).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(first.getId());
            assertThat(summary.groupId()).isNotNull();
            assertThat(summary.sourceCount()).isEqualTo(2);
            assertThat(summary.sourceNames()).containsExactly("그룹출처A", "그룹출처B");
            assertThat(summary.status()).isEqualTo("ACTIVE");
            assertThat(summary.commentCount()).isEqualTo(3); // 출처별 반응은 합산하지 않는다.
        });
        assertThat(response.meta().totalElements()).isEqualTo(1);
        assertThat(response.meta().totalPages()).isEqualTo(1);
    }

    @Test
    @DisplayName("출처 필터로 대표 출처가 빠지면 남은 출처를 목록 대표로 사용한다")
    void sourceFilterChoosesRepresentativeFromEligibleMembers() {
        keywordRepository.deleteAll();
        Source firstSource = sourceRepository.save(
                new Source("필터출처A", "https://filter-a.example.com", "group-filter-a", true));
        Source secondSource = sourceRepository.save(
                new Source("필터출처B", "https://filter-b.example.com", "group-filter-b", true));
        Deal first = saveDeal(firstSource, "group-filter-1", "기타", DealStatus.ACTIVE);
        Deal second = saveDeal(secondSource, "group-filter-2", "기타", DealStatus.ACTIVE);
        joinGroup(first, second);

        DealSummaryResponse summary = dealService
                .findDeals(0, 20, "latest", List.of(secondSource.getId()), null, null, null, false)
                .items().get(0);

        assertThat(summary.id()).isEqualTo(second.getId());
        assertThat(summary.sourceCount()).isEqualTo(1);
        assertThat(summary.sourceNames()).containsExactly("필터출처B");
    }

    @Test
    @DisplayName("그룹 상세는 요청한 딜 기준을 유지하고 출처별 원문 가격 상태와 미확인을 보존한다")
    void groupedDetailExposesSourcePostsWithoutSummingComments() {
        keywordRepository.deleteAll();
        Source firstSource = sourceRepository.save(
                new Source("상세출처A", "https://detail-a.example.com", "group-detail-a", true));
        Source secondSource = sourceRepository.save(
                new Source("상세출처B", "https://detail-b.example.com", "group-detail-b", true));
        Deal first = saveDeal(firstSource, "group-detail-1", "기타", DealStatus.ACTIVE, 4);
        OffsetDateTime later = first.getPostedAt().plusMinutes(1);
        Deal second = dealRepository.save(new Deal(
                secondSource, "다른 원문 제목", null, null, null, null, "USD",
                "기타", "원문 판매처", null, null, "https://cat.example.com/group-detail-2",
                "https://shop.example.com/item", "group-detail-2", null,
                DealStatus.EXPIRED, later, later));
        DealGroup group = joinGroup(first, second);

        var detail = dealService.findDeal(first.getId());

        assertThat(detail.groupId()).isEqualTo(group.getId());
        assertThat(detail.title()).isEqualTo(first.getTitle());
        assertThat(detail.price()).isEqualByComparingTo("1000");
        assertThat(detail.status()).isEqualTo("ACTIVE");
        assertThat(detail.sourcePosts()).hasSize(2);
        assertThat(detail.sourcePosts()).extracting(post -> post.sourceName())
                .containsExactlyInAnyOrder("상세출처A", "상세출처B");
        assertThat(detail.sourcePosts()).extracting(post -> post.commentCount())
                .containsExactlyInAnyOrder(4, null);
        assertThat(detail.sourcePosts().get(0)).satisfies(post -> {
            assertThat(post.dealId()).isEqualTo(second.getId());
            assertThat(post.title()).isEqualTo("다른 원문 제목");
            assertThat(post.price()).isNull();
            assertThat(post.currency()).isEqualTo("USD");
            assertThat(post.shopName()).isEqualTo("원문 판매처");
            assertThat(post.status()).isEqualTo("EXPIRED");
            assertThat(post.productUrl()).isEqualTo("https://shop.example.com/item");
        });
        assertThat(detail.sourcePosts().get(1)).satisfies(post -> {
            assertThat(post.title()).isEqualTo(first.getTitle());
        assertThat(post.price()).isEqualByComparingTo("1000");
            assertThat(post.currency()).isEqualTo("KRW");
            assertThat(post.shopName()).isNull();
        });
        assertThat(detail.sourcePosts()).extracting(post -> post.originalUrl())
                .containsExactlyInAnyOrder(
                        "https://cat.example.com/group-detail-1",
                        "https://cat.example.com/group-detail-2"
                );
    }

    private DealGroup joinGroup(Deal representative, Deal member) {
        DealGroup group = dealGroupRepository.save(new DealGroup(representative));
        representative.joinGroup(group);
        member.joinGroup(group);
        dealRepository.flush();
        return group;
    }

    private Deal saveDeal(Source source, String externalId, String category, DealStatus status) {
        return saveDeal(source, externalId, category, status, null);
    }

    private Deal saveDeal(Source source, String externalId, String category, DealStatus status, Integer commentCount) {
        OffsetDateTime now = OffsetDateTime.now();
        return dealRepository.save(new Deal(
                source, "테스트 딜 " + externalId, null, 1000L, null, null, "KRW",
                category, null, commentCount, null, "https://cat.example.com/" + externalId, null, externalId,
                null, status, now, now
        ));
    }
}
