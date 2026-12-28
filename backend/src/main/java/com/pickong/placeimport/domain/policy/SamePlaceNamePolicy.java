package com.pickong.placeimport.domain.policy;

import com.pickong.placeimport.domain.vo.PlaceOption;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * 한 건물의 장소 중 본문의 이름이 가리키는 곳을 고릅니다. 고를 근거가 부족하면 빈 값이고 사용자가 확인합니다.
 * <ol>
 *   <li>이름이 같음 (공백 · 부호 무시). 같은 이름이 두 번 등록됐으면 먼저 등록된 곳</li>
 *   <li>이름이 서로 포함되는 곳이 <b>하나뿐</b>이고, 아래 중 하나
 *     <ul>
 *       <li>본문은 브랜드만, 장소는 지점까지: 스타벅스 → 스타벅스 강남점, 올리브영 → 씨제이올리브영 명동점</li>
 *       <li>본문은 지점까지, 장소는 브랜드만: 본죽 성수점 → 본죽</li>
 *       <li>장소 이름 앞에 법인 이름만 더 붙음: 올리브영 명동점 → 씨제이올리브영 명동점</li>
 *     </ul>
 *   </li>
 * </ol>
 * 이름이 포함된다는 것만으로는 고르지 않습니다. "미니"와 "블루미니"는 다른 가게입니다. 브랜드인지는 같은 모양의 이름이
 * <b>다른 건물에도 여러 곳</b> 있는지로 판단합니다. 브랜드 목록을 따로 두지 않아도 되고, 한 곳뿐인 가게는 확인받게 됩니다.
 */
final class SamePlaceNamePolicy {

    /** 같은 모양의 이름이 다른 건물에 이만큼 있어야 브랜드로 봅니다. */
    static final int MIN_OTHER_BRANCHES = 3;

    /** 상가 정보의 지점명 12,048개 중 가장 긴 것이 10자 */
    private static final int MAX_BRANCH_LENGTH = 10;
    private static final int MIN_NAME_LENGTH = 2;
    /** "점"으로 끝나지만 지점이 아니라 업종 · 시설을 가리키는 말 */
    private static final List<String> NOT_BRANCH = List.of("백화점", "전문점", "할인점", "음식점", "편의점", "판매점", "면세점");

    private SamePlaceNamePolicy() {
    }

    /**
     * @param sameBuilding    같은 건물의 장소
     * @param wholeBuilding   sameBuilding이 그 건물의 장소 전부인지. 전부가 아니면 "하나뿐"을 알 수 없어 이름이 같은 곳만 고름
     * @param elsewhere       이름으로 찾은 다른 건물의 장소 (브랜드인지 판단하는 근거)
     */
    static Optional<PlaceOption> find(String name, List<PlaceOption> sameBuilding, boolean wholeBuilding,
                                      List<PlaceOption> elsewhere) {
        String key = TextKeys.key(name);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        Optional<PlaceOption> exact = sameBuilding.stream().filter(p -> key.equals(TextKeys.key(p.name()))).findFirst();
        if (exact.isPresent() || !wholeBuilding || TextKeys.length(key) < MIN_NAME_LENGTH) {
            return exact;
        }
        List<PlaceOption> related = sameBuilding.stream().filter(p -> isRelated(key, TextKeys.key(p.name()))).toList();
        if (related.stream().map(p -> TextKeys.key(p.name())).distinct().count() != 1) {
            return Optional.empty();
        }
        PlaceOption only = related.get(0);
        return isSamePlace(key, TextKeys.key(only.name()), elsewhere) ? Optional.of(only) : Optional.empty();
    }

    private static boolean isRelated(String key, String placeKey) {
        return placeKey.contains(key) || TextKeys.length(placeKey) >= MIN_NAME_LENGTH && key.contains(placeKey);
    }

    private static boolean isSamePlace(String key, String placeKey, List<PlaceOption> elsewhere) {
        int at = placeKey.indexOf(key);
        if (at < 0) {
            return key.startsWith(placeKey) && isBranch(key.substring(placeKey.length()))
                    && buildings(elsewhere, other -> other.startsWith(placeKey)) >= MIN_OTHER_BRANCHES;
        }
        String brand = placeKey.substring(0, at) + key;
        String rest = placeKey.substring(brand.length());
        if (isBranch(rest)) {
            return buildings(elsewhere, other -> other.startsWith(brand) && isBranch(other.substring(brand.length())))
                    >= MIN_OTHER_BRANCHES;
        }
        // 다른 건물에도 "…역삼점"이 있으면 본문의 이름은 브랜드가 빠진 지점 이름뿐이라 근거가 되지 않습니다.
        return rest.isEmpty() && key.endsWith("점")
                && buildings(elsewhere, other -> !other.equals(key) && other.endsWith(key)) == 0;
    }

    private static boolean isBranch(String text) {
        int length = TextKeys.length(text);
        return length >= 2 && length <= MAX_BRANCH_LENGTH && text.endsWith("점")
                && NOT_BRANCH.stream().noneMatch(text::endsWith);
    }

    /** 조건에 맞는 이름이 있는 건물 수. 한 건물에 여러 번 등록된 것은 한 번만 셉니다. */
    private static long buildings(List<PlaceOption> elsewhere, Predicate<String> name) {
        return elsewhere.stream().filter(p -> name.test(TextKeys.key(p.name()))).map(PlaceOption::address).distinct().count();
    }
}
