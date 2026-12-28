package com.pickong.placeimport.domain.policy;

import com.pickong.placeimport.domain.policy.AddressNormalizer.RoadAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 도로명주소가 가리키는 건물. 표기가 달라도(서울 ↔ 서울특별시, 층 · 호수, 띄어쓰기) 같은 건물인지 비교합니다.
 * <p>도로명 · 건물번호가 없는 주소(지번, 동네 · 도로명까지만)는 건물을 알 수 없어 만들지 않습니다.
 *
 * @param sido    시도의 짧은 이름 (예: 서울). 주소에 없으면 null
 * @param sigungu 시 · 군 · 구 (예: 성남시, 분당구). 주소에 없으면 빈 값
 */
public record BuildingAddress(String sido, Set<String> sigungu, String road, boolean underground, int mainNo, int subNo) {

    /** 띄어 쓴 길 이름: "테헤란로 4길 12" → "테헤란로4길 12" */
    private static final Pattern SPACED_ROAD = Pattern.compile("(?<=[가-힣0-9]로)\\s+(?=\\d+[가-힣]?길(?:\\s|\\d|$))");
    /** 붙여 쓴 번호: "논현로508" → "논현로 508". "테헤란로4길"은 길 이름이라 나누지 않음 */
    private static final Pattern JOINED_NUMBER = Pattern.compile("(?<=[가-힣0-9][로길])(?=\\d+(?:-\\d+)?(?:[\\s,(]|$))");
    private static final Pattern SEPARATOR = Pattern.compile("[^가-힣A-Za-z0-9]+");
    private static final Pattern SIGUNGU = Pattern.compile("^[가-힣]+[시군구]$");
    private static final Map<String, String> SIDO = sidoNames();
    private static final Map<String, String> FULL_SIDO = Map.ofEntries(
            Map.entry("서울", "서울특별시"), Map.entry("부산", "부산광역시"), Map.entry("대구", "대구광역시"),
            Map.entry("인천", "인천광역시"), Map.entry("광주", "광주광역시"), Map.entry("대전", "대전광역시"),
            Map.entry("울산", "울산광역시"), Map.entry("세종", "세종특별자치시"), Map.entry("경기", "경기도"),
            Map.entry("강원", "강원특별자치도"), Map.entry("충북", "충청북도"), Map.entry("충남", "충청남도"),
            Map.entry("전북", "전북특별자치도"), Map.entry("전남", "전라남도"), Map.entry("경북", "경상북도"),
            Map.entry("경남", "경상남도"), Map.entry("제주", "제주특별자치도"));

    public static Optional<BuildingAddress> parse(String address) {
        if (address == null) {
            return Optional.empty();
        }
        String text = JOINED_NUMBER.matcher(SPACED_ROAD.matcher(address).replaceAll("")).replaceAll(" ");
        return AddressNormalizer.roadAddress(text).map(road -> of(text, road));
    }

    private static BuildingAddress of(String text, RoadAddress road) {
        String sido = null;
        Set<String> sigungu = new LinkedHashSet<>();
        for (String token : SEPARATOR.split(text)) {
            if (token.equals(road.road())) {
                break;
            }
            if (sido == null && SIDO.containsKey(token)) {
                sido = SIDO.get(token);
            } else if (SIGUNGU.matcher(token).matches()) {
                sigungu.add(token);
            }
        }
        return new BuildingAddress(sido, sigungu, road.road(), road.underground(), road.mainNo(), road.subNo());
    }

    /**
     * 도로명 · 건물번호(지하 포함)가 같고, 두 주소에 모두 있는 시도 · 시군구도 같아야 합니다. 같은 도로명 · 번호가 다른 도시에도
     * 있으므로, 한쪽에 지역이 없어 비교할 것이 하나도 없으면 같은 건물로 보지 않습니다.
     */
    boolean isSameBuilding(BuildingAddress other) {
        boolean compareSido = sido != null && other.sido != null;
        boolean compareSigungu = !sigungu.isEmpty() && !other.sigungu.isEmpty();
        return road.equals(other.road) && underground == other.underground
                && mainNo == other.mainNo && subNo == other.subNo
                && (compareSido || compareSigungu)
                && (!compareSido || sido.equals(other.sido))
                // "성남시 분당구"를 "분당구"로만 적기도 해서 한쪽이 다른 쪽을 포함하면 같은 곳
                && (!compareSigungu || sigungu.containsAll(other.sigungu) || other.sigungu.containsAll(sigungu));
    }

    /** 상가 정보와 같은 형식의 도로명주소 (예: 서울특별시 강남구 논현로 508-1). 시도나 시군구가 없으면 빈 값 */
    public Optional<String> fullText() {
        String fullSido = sido == null ? null : FULL_SIDO.get(sido);
        if (fullSido == null || (sigungu.isEmpty() && !"세종".equals(sido))) {
            return Optional.empty();
        }
        List<String> parts = new ArrayList<>();
        parts.add(fullSido);
        parts.addAll(sigungu);
        parts.add(road);
        if (underground) {
            parts.add("지하");
        }
        parts.add(subNo == 0 ? String.valueOf(mainNo) : mainNo + "-" + subNo);
        return Optional.of(String.join(" ", parts));
    }

    private static Map<String, String> sidoNames() {
        Map<String, String> names = new HashMap<>();
        names.put("서울특별시", "서울");
        List.of("부산", "대구", "인천", "광주", "대전", "울산").forEach(city -> names.put(city + "광역시", city));
        List.of("서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종").forEach(city -> {
            names.put(city, city);
            names.put(city + "시", city);
        });
        names.put("세종특별자치시", "세종");
        List.of("경기", "강원", "제주").forEach(province -> {
            names.put(province, province);
            names.put(province + "도", province);
            names.put(province + "특별자치도", province);
        });
        Map.of("충청북도", "충북", "충청남도", "충남", "전라북도", "전북", "전라남도", "전남", "경상북도", "경북", "경상남도", "경남")
                .forEach((full, shortName) -> {
                    names.put(full, shortName);
                    names.put(shortName, shortName);
                });
        names.put("전북특별자치도", "전북");
        return Map.copyOf(names);
    }
}
