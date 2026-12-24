package com.pickdeal.deal.domain;

import java.util.List;
import java.util.Optional;
import java.time.OffsetDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DealRepository extends JpaRepository<Deal, Long> {

    @Query("select d.externalId from Deal d where d.source.id = :sourceId and d.externalId in :externalIds")
    List<String> findKnownExternalIds(@Param("sourceId") Long sourceId,
            @Param("externalIds") List<String> externalIds);

    /** 상세를 확인하지 못했고 시도 횟수가 남은 글. 이번 목록에 있는 글로만 범위를 제한한다. */
    @Query("""
            select d.externalId from Deal d
            where d.source.id = :sourceId and d.externalId in :externalIds
              and d.detailCheckedAt is null and d.detailAttempts < :maxAttempts
            """)
    List<String> findDetailPendingExternalIds(@Param("sourceId") Long sourceId,
            @Param("externalIds") List<String> externalIds, @Param("maxAttempts") int maxAttempts);

    /**
     * 사용자가 숨기지 않은 활성 출처의 딜을 조회한다(docs/01 §3.2의 출처 숨김 규칙).
     * 종료/품절 딜도 포함한다 — 목록에서 상태 뱃지로 구분해 보여주는 게 관례라 조용히 숨기지 않는다.
     * 표시/숨김 설정 행이 없으면 "표시"가 기본이므로, {@code visible = false}인 경우만 제외한다.
     * 출처는 fetch join으로 함께 로딩(목록 응답에 출처명이 필요).
     */
    @Query("""
            select d from Deal d
            join fetch d.source s
            left join fetch d.dealGroup g
            left join fetch g.representativeDeal
            where s.active = true
              and not exists (
                    select sv.id from SourceVisibility sv
                    where sv.userId = :userId
                      and sv.source = s
                      and sv.visible = false
              )
            """)
    List<Deal> findVisibleDeals(@Param("userId") Long userId);

    /**
     * 카테고리 필터 목록용. {@link #findVisibleDeals}와 같은 출처 조건에서 (출처 코드, 원본 분류) 조합만 집계한다.
     * 표준 카테고리 변환은 {@link DealCategory#from(String, String)}이 맡아 규칙을 한곳에 둔다.
     */
    @Query("""
            select s.code as sourceCode, d.category as category
            from Deal d
            join d.source s
            where s.active = true
              and not exists (
                    select sv.id from SourceVisibility sv
                    where sv.userId = :userId
                      and sv.source = s
                      and sv.visible = false
              )
            group by s.code, d.category
            """)
    List<SourceCategory> findVisibleSourceCategories(@Param("userId") Long userId);

    /**
     * 쇼핑몰 필터 목록용. {@link #findVisibleDeals}와 같은 출처 조건에서 원본 판매처 이름별 게시글 수를 집계한다.
     * 별칭 통합은 {@link ShopFilterNames#canonical(String)}이 맡는다. 그룹이 아니라 게시글 수를 센다.
     */
    @Query("""
            select d.shopName as shopName, count(d) as dealCount
            from Deal d
            join d.source s
            where s.active = true
              and d.shopName is not null
              and not exists (
                    select sv.id from SourceVisibility sv
                    where sv.userId = :userId
                      and sv.source = s
                      and sv.visible = false
              )
            group by d.shopName
            """)
    List<ShopCount> countVisibleDealsByShopName(@Param("userId") Long userId);

    /**
     * 최신순 목록의 2단계: 이번 페이지 카드에 속한 Deal 중 목록 조건(출처 표시·출처·쇼핑몰)을 만족하는 구성원만 읽는다.
     * 빈 목록은 JPQL {@code in}에서 쓰지 않으므로 호출 측이 일치하지 않는 값과 all 플래그로 넘긴다.
     */
    @Query("""
            select d from Deal d
            join fetch d.source s
            left join fetch d.dealGroup g
            left join fetch g.representativeDeal
            where (g.id in :groupIds or (g is null and d.id in :dealIds))
              and s.active = true
              and not exists (
                    select sv.id from SourceVisibility sv
                    where sv.userId = :userId
                      and sv.source = s
                      and sv.visible = false
              )
              and (:allSources = true or s.id in :sourceIds)
              and (:allShops = true or d.shopName in :shopNames)
            """)
    List<Deal> findVisibleCardMembers(
            @Param("userId") Long userId,
            @Param("groupIds") List<Long> groupIds,
            @Param("dealIds") List<Long> dealIds,
            @Param("allSources") boolean allSources,
            @Param("sourceIds") List<Long> sourceIds,
            @Param("allShops") boolean allShops,
            @Param("shopNames") List<String> shopNames);

    interface SourceCategory {
        String getSourceCode();

        String getCategory();
    }

    interface ShopCount {
        String getShopName();

        long getDealCount();
    }

    /** 상세 조회용. 출처를 fetch join해 N+1을 피한다. */
    @Query("select d from Deal d join fetch d.source left join fetch d.dealGroup where d.id = :id")
    Optional<Deal> findByIdWithSource(@Param("id") Long id);

    /** 상세 화면의 교차 출처 원문 목록용. 출처 표시 설정과 무관하게 그룹 원본을 모두 보존해 보여준다. */
    @Query("select d from Deal d join fetch d.source where d.dealGroup.id = :groupId")
    List<Deal> findByDealGroupIdWithSource(@Param("groupId") Long groupId);

    /** 중복 수집 방지용 — ({@code sourceId}, {@code externalId}) 유니크 제약과 짝을 이룬다. */
    boolean existsBySourceIdAndExternalId(Long sourceId, String externalId);

    /** 출처의 최초 수집 여부 판별용 — 딜이 하나라도 있으면 증분 수집한다. */
    boolean existsBySourceId(Long sourceId);

    boolean existsByDealGroupIdAndSourceId(Long groupId, Long sourceId);

    /** 재수집 시 기존 딜 갱신용 조회. */
    Optional<Deal> findBySourceIdAndExternalId(Long sourceId, String externalId);

    /**
     * 상품 URL이 같은 다른 출처 Deal을 후보로 찾는다.
     *
     * <p>제목은 출처마다 작성자가 달라 같게 정규화되는 일이 드물다. 상품 URL은 그보다 강한
     * 근거이므로(docs/05 A.4) 제목 일치를 전제하지 않고 따로 조회한다.
     */
    @Query("""
            select d from Deal d
            left join fetch d.dealGroup
            where d.source.id <> :sourceId
              and d.productUrl = :productUrl
            """)
    List<Deal> findCrossSourceCandidatesByProductUrl(
            @Param("sourceId") Long sourceId,
            @Param("productUrl") String productUrl
    );

    /** 정규화 제목이 정확히 같은 다른 출처 Deal을 1차 후보로 찾는다. */
    @Query("""
            select d from Deal d
            left join fetch d.dealGroup
            where d.source.id <> :sourceId
              and d.titleNormHash = :titleNormHash
            """)
    List<Deal> findCrossSourceCandidates(
            @Param("sourceId") Long sourceId,
            @Param("titleNormHash") String titleNormHash
    );

    /** 과거 해시와 무관하게 같은 가격의 교차 출처 후보를 현재 제목 규칙으로 재검증한다. */
    @Query("""
            select d from Deal d
            join fetch d.source
            left join fetch d.dealGroup
            where d.source.id <> :sourceId and d.price = :price
            """)
    List<Deal> findCrossSourceCandidatesByPrice(@Param("sourceId") Long sourceId, @Param("price") java.math.BigDecimal price);

    /**
     * 보관 기간 정리 1단계: 모든 구성원의 게시 시각이 기준보다 오래된 그룹의 연결을 끊는다.
     * 최근 구성원이 하나라도 있는 그룹은 오래된 구성원까지 그대로 둔다(docs/04 §4).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update deal set group_id = null
            where group_id in (
                select group_id from (
                    select group_id from deal
                    where group_id is not null
                    group by group_id
                    having max(posted_at) < :cutoff
                ) expired
            )
            """, nativeQuery = true)
    int detachExpiredGroups(@Param("cutoff") OffsetDateTime cutoff);

    /** 보관 기간 정리 3단계: 그룹에 속하지 않고 어떤 그룹의 대표도 아닌 오래된 Deal을 삭제한다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            delete from deal
            where group_id is null
              and posted_at < :cutoff
              and not exists (select 1 from deal_group g where g.representative_deal_id = deal.id)
            """, nativeQuery = true)
    int deleteExpiredUngrouped(@Param("cutoff") OffsetDateTime cutoff);
}
