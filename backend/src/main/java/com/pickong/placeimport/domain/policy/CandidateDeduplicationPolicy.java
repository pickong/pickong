package com.pickong.placeimport.domain.policy;

import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 한 글에서 같은 장소가 여러 번 나오면 처음 나온 후보만 남기고 나머지는 "중복"으로 표시합니다(화면 목록에서 빠짐).
 * <ul>
 *   <li>둘 다 확인됐으면 같은 장소일 때만 중복</li>
 *   <li>하나라도 확인되지 않았으면 이름(공백 · 부호 무시)이 같고, 뒤에 나온 후보에 주소가 없거나 주소가 같을 때 중복</li>
 * </ul>
 * 중복은 목록에서 사라지므로 이름이 같아도 주소나 동네가 다르면(체인점의 두 지점) 중복으로 보지 않습니다.
 */
public final class CandidateDeduplicationPolicy {

    private CandidateDeduplicationPolicy() {
    }

    /**
     * @param tempId    후보 id
     * @param matchedId 확인된 장소 id. 없으면 null
     */
    public record Item(String tempId, String matchedId, ExtractedCandidate candidate) {
    }

    /** items와 같은 순서로, 중복이면 처음 나온 후보의 tempId · 아니면 null */
    public static List<String> duplicateOf(List<Item> items) {
        List<Item> kept = new ArrayList<>();
        List<String> result = new ArrayList<>(items.size());
        for (Item item : items) {
            Optional<Item> first = kept.stream().filter(k -> isDuplicate(k, item)).findFirst();
            if (first.isEmpty()) {
                kept.add(item);
            }
            result.add(first.map(Item::tempId).orElse(null));
        }
        return result;
    }

    private static boolean isDuplicate(Item first, Item later) {
        if (first.matchedId() != null && later.matchedId() != null) {
            return first.matchedId().equals(later.matchedId());
        }
        ExtractedCandidate a = first.candidate();
        ExtractedCandidate b = later.candidate();
        if (!TextKeys.key(a.name()).equals(TextKeys.key(b.name()))) {
            return false;
        }
        if (b.address() != null) {
            return a.address() != null && sameAddress(a.address(), b.address());
        }
        return a.region() == null || b.region() == null || TextKeys.key(a.region()).equals(TextKeys.key(b.region()));
    }

    private static boolean sameAddress(String a, String b) {
        Optional<BuildingAddress> x = BuildingAddress.parse(a);
        Optional<BuildingAddress> y = BuildingAddress.parse(b);
        return TextKeys.key(a).equals(TextKeys.key(b))
                || x.isPresent() && y.isPresent() && x.get().isSameBuilding(y.get());
    }
}
