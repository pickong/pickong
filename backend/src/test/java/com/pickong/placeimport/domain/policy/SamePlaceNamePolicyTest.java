package com.pickong.placeimport.domain.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.placeimport.domain.vo.PlaceOption;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SamePlaceNamePolicyTest {

    private static final List<PlaceOption> NONE = List.of();

    @Test
    @DisplayName("이름이 같으면(공백 · 부호 무시) 고름. 같은 이름이 두 번 등록됐으면 먼저 등록된 곳")
    void sameName() {
        assertThat(find("JS·갤러리", building("js 갤러리", "갤러리", "JS갤러리"), NONE)).isEqualTo("js 갤러리");
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "스타벅스,          스타벅스 강남점,        스타벅스",
            "올리브영,          씨제이올리브영 명동점,  씨제이올리브영",
            "본죽 성수점,       본죽,                   본죽",
    })
    @DisplayName("브랜드만 적혔거나 지점까지 적혔어도, 같은 모양의 이름이 다른 건물 3곳에 있으면 고름")
    void branchOfBrand(String name, String place, String brand) {
        assertThat(find(name, building("다른 가게", place), branches(brand, 3))).isEqualTo(place);
        assertThat(find(name, building("다른 가게", place), branches(brand, 2))).isNull();
    }

    @Test
    @DisplayName("한 건물에 여러 번 등록된 지점은 한 곳으로 셈")
    void countsBuildingsNotRows() {
        PlaceOption one = place("스타벅스 역삼점", "서울특별시 강남구 역삼로 1");

        assertThat(find("스타벅스", building("스타벅스 강남점"), List.of(one, one, one))).isNull();
    }

    @ParameterizedTest(name = "{0} ↛ {1}")
    @CsvSource({
            "미니,         블루미니",
            "오뚜기센터,   오뚜기사우회오뚜기 센터점",
            "덮밥플러스,   밥플",
            "안동집,       안동집한우관",
            "소다,         소다롯데 백화점",
            "라면,         라면전문점",
    })
    @DisplayName("이름이 포함되기만 하는 다른 가게는, 비슷한 이름이 다른 건물에 있어도 고르지 않음")
    void containedButDifferent(String name, String place) {
        assertThat(find(name, building(place), List.of(place(place, "다른 주소 1"), place(place, "다른 주소 2"),
                place(place, "다른 주소 3")))).isNull();
    }

    @Test
    @DisplayName("같은 건물에 그 브랜드가 든 이름이 둘 이상이면 고르지 않음")
    void severalBranchesInOneBuilding() {
        List<PlaceOption> building = building("씨제이올리브영롯데월드몰점", "씨제이올리브영롯데월드몰 플러스점");

        assertThat(find("올리브영", building, branches("씨제이올리브영", 5))).isNull();
    }

    @Test
    @DisplayName("앞에 법인 이름만 더 붙은 같은 지점은 고름. 본문의 이름이 지점 이름뿐이면 고르지 않음")
    void companyName() {
        assertThat(find("올리브영 명동점", building("씨제이올리브영 명동점"), NONE)).isEqualTo("씨제이올리브영 명동점");
        assertThat(find("역삼점", building("이마트 역삼점"), List.of(place("스타벅스 역삼점", "다른 주소")))).isNull();
    }

    @Test
    @DisplayName("건물의 장소를 다 보지 못했으면 이름이 같은 곳만 고름")
    void partialBuilding() {
        List<PlaceOption> building = building("스타벅스 강남점");

        assertThat(SamePlaceNamePolicy.find("스타벅스", building, false, branches("스타벅스", 5))).isEmpty();
        assertThat(SamePlaceNamePolicy.find("스타벅스강남점", building, false, NONE)).contains(building.get(0));
    }

    private static String find(String name, List<PlaceOption> building, List<PlaceOption> elsewhere) {
        return SamePlaceNamePolicy.find(name, building, true, elsewhere).map(PlaceOption::name).orElse(null);
    }

    private static List<PlaceOption> building(String... names) {
        return Arrays.stream(names).map(n -> place(n, "서울특별시 강남구 논현로 508")).toList();
    }

    private static List<PlaceOption> branches(String brand, int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> place(brand + " " + i + "호점", "서울특별시 강남구 역삼로 " + i)).toList();
    }

    private static PlaceOption place(String name, String address) {
        return new PlaceOption(name + "@" + address, name, address, null);
    }
}
