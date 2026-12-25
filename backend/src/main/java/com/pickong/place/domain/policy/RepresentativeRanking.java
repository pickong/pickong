package com.pickong.place.domain.policy;

import java.util.Map;

/**
 * 지도 격자 한 칸에서 대표 장소 후보를 고르는 순서.
 *
 * <p>순서는 두 단계이고 서로 다른 뜻입니다.
 * <ol>
 *   <li>등급(tier): 서비스가 정한 중요도. 작을수록 먼저입니다. 카테고리마다 정하고, 정하지 않은 카테고리는 {@link #DEFAULT_TIER}입니다.
 *   <li>같은 등급 안의 순서: 장소 공개 id(무작위 UUID) 순. 누가 언제 보든 같은 장소를 고르려고 쓰는 고정값일 뿐이며, 인기나 중요도가 아닙니다.
 * </ol>
 *
 * @param candidatesPerCell 한 칸에서 돌려줄 후보 수. 화면은 이 중 한 곳을 그리고, 나머지는 화면 밖 · 이미 표시한 장소일 때 대신 씁니다
 * @param categoryTiers     카테고리 → 등급
 */
public record RepresentativeRanking(int candidatesPerCell, Map<String, Integer> categoryTiers) {

    public static final int DEFAULT_TIER = 1;

    /** 지금 쓰는 순서. 카테고리 등급은 업종 구분이 충분해진 뒤에 정하므로 아직 모두 같은 등급입니다. */
    public static final RepresentativeRanking CURRENT = new RepresentativeRanking(5, Map.of());

    public RepresentativeRanking {
        if (candidatesPerCell < 1) {
            throw new IllegalArgumentException("후보는 한 곳 이상이어야 합니다");
        }
        categoryTiers = Map.copyOf(categoryTiers);
    }
}
