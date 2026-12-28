package com.pickong.placeimport.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.placeimport.domain.policy.CandidateDeduplicationPolicy.Item;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CandidateDeduplicationPolicyTest {

    @Test
    @DisplayName("같은 장소로 확인된 후보 · 확인 안 된 같은 이름 후보는 처음 나온 후보의 중복")
    void duplicates() {
        List<String> result = CandidateDeduplicationPolicy.duplicateOf(List.of(
                item("c1", "onyu", "카페 온유", "서울 성동구 연무장길 12", "성수동"),
                item("c2", null, "노을 전망대", null, null),
                item("c3", "onyu", "온유", "서울 성동구 연무장길 12", null),
                item("c4", null, "노을전망대", null, null),
                item("c5", "momo", "모모", "서울 성동구 서울숲길 1", null)));

        assertThat(result).containsExactly(null, null, "c1", "c2", null);
    }

    @Test
    @DisplayName("이미 확인된 장소를 주소 없이 다시 언급하면 중복")
    void mentionedAgainWithoutAddress() {
        List<String> result = CandidateDeduplicationPolicy.duplicateOf(List.of(
                item("c1", "onyu", "카페 온유", "서울 성동구 연무장길 12", "성수동"),
                item("c2", null, "카페온유", null, null),
                item("c3", null, "카페 온유", null, "성수동")));

        assertThat(result).containsExactly(null, "c1", "c1");
    }

    @Test
    @DisplayName("이름이 같아도 주소 · 동네가 다르면 다른 지점이라 목록에서 빼지 않음. 표기만 다른 주소는 중복")
    void branchesAreNotDuplicates() {
        List<String> result = CandidateDeduplicationPolicy.duplicateOf(List.of(
                item("c1", null, "스타벅스", "서울 강남구 논현로 508", null),
                item("c2", null, "스타벅스", "서울 강남구 논현로 88", null),
                item("c3", null, "스타벅스", "서울 성동구 성수동2가 300-1", "성수동"),
                item("c4", null, "스타벅스", "서울특별시 강남구 논현로508 2층", null),
                item("c5", null, "모모", null, "성수동"),
                item("c6", null, "모모", null, "연남동")));

        assertThat(result).containsExactly(null, null, null, "c1", null, null);
    }

    @Test
    @DisplayName("주소 없이 먼저 나온 후보 때문에 주소가 있는 후보를 빼지 않음")
    void keepsTheOneWithAddress() {
        List<String> result = CandidateDeduplicationPolicy.duplicateOf(List.of(
                item("c1", null, "카페 온유", null, null),
                item("c2", "onyu", "카페 온유", "서울 성동구 연무장길 12", null)));

        assertThat(result).containsExactly(null, null);
    }

    private static Item item(String tempId, String matchedId, String name, String address, String region) {
        return new Item(tempId, matchedId, new ExtractedCandidate(name, address, region, null));
    }
}
