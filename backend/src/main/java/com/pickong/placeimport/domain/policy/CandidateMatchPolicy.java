package com.pickong.placeimport.domain.policy;

import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import com.pickong.placeimport.domain.vo.MatchResult;
import com.pickong.placeimport.domain.vo.PlaceOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 추출한 후보와 우리 DB 장소의 일치도(0~1)를 계산해, 자동으로 고를 장소와 사용자가 확인해야 할 후보를 나눕니다.
 * <p>일치도 = 이름 0.6 + 위치 0.4
 * <ul>
 *   <li>이름: 공백 · 부호를 뺀 이름이 같으면 1, 한쪽이 다른 쪽을 포함하면 0.6~0.9(길이가 비슷할수록 높음),
 *       아니면 두 글자 묶음 유사도 × 0.8</li>
 *   <li>위치: 같은 건물({@link BuildingAddress})이면 1, 주소의 구 · 동 · 길 이름이 일부 겹치면 0.4~0.8, 하나도 안 겹치면 0.
 *       주소가 없고 동네 이름만 있으면 포함 0.8 · 아니면 0.1. 비교할 위치 정보가 없으면 0.5</li>
 * </ul>
 * <b>자동으로 고르는 기준은 일치도가 아닙니다.</b> 같은 건물({@link BuildingAddress})이고 이름이 같은 가게를 가리킬 때
 * ({@link SamePlaceNamePolicy})만 고릅니다. 아니면 "확인 필요"로 두고 일치도 순으로 비슷한 장소를 보여 줍니다. 주소가 없거나
 * 비교할 수 없을 때도 고르지 않습니다. 다른 가게를 틀리게 저장하는 것보다 한 번 확인받는 쪽이 낫기 때문입니다.
 */
public final class CandidateMatchPolicy {

    /** 이보다 낮은 장소는 비슷한 장소로도 보여 주지 않습니다. */
    static final double MIN_SUGGESTION = 0.5;

    /** 이름이 이보다 안 비슷하면 같은 건물이어도 보여 주지 않습니다. (같은 건물의 "…강남점"끼리는 0.3 안팎, 한 글자 오타는 0.4 이상) */
    static final double MIN_SUGGESTION_NAME = 0.4;

    static final int MAX_ALTERNATIVES = 3;

    private static final double NAME_WEIGHT = 0.6;
    private static final double LOCATION_WEIGHT = 0.4;
    private static final double UNKNOWN_LOCATION = 0.5;

    /** 주소에서 지역을 가리키는 낱말 (경기도 · 성동구 · 성수동2가 · 연무장길 …) */
    private static final Pattern AREA_TOKEN = Pattern.compile("^[가-힣A-Za-z0-9]+(?:도|시|구|군|동|읍|면|리|가|로|길)$");
    /** 동네 이름의 끝(성수1가1동 → 성수, 망원동 → 망원) */
    private static final Pattern REGION_SUFFIX = Pattern.compile("(\\d+가)?\\d*동$");

    private CandidateMatchPolicy() {
    }

    /**
     * @param building 후보의 주소에 있는 장소 전부. 주소가 불완전해 찾지 못했으면 빈 목록
     * @param byName   이름으로 찾은 장소
     */
    public static MatchResult match(ExtractedCandidate candidate, List<PlaceOption> building, List<PlaceOption> byName) {
        Map<String, PlaceOption> options = new LinkedHashMap<>();
        building.forEach(p -> options.putIfAbsent(p.id(), p));
        byName.forEach(p -> options.putIfAbsent(p.id(), p));
        Map<Boolean, List<PlaceOption>> bySameBuilding = options.values().stream()
                .collect(Collectors.partitioningBy(p -> sameBuilding(candidate, p)));
        Optional<PlaceOption> found = SamePlaceNamePolicy.find(candidate.name(), bySameBuilding.get(true),
                !building.isEmpty(), bySameBuilding.get(false));

        List<Scored> ranked = options.values().stream()
                .filter(p -> found.isEmpty() || !found.get().id().equals(p.id()))
                .filter(p -> nameScore(candidate.name(), p.name()) >= MIN_SUGGESTION_NAME)
                .map(p -> new Scored(p.id(), score(candidate, p)))
                .filter(s -> s.score() >= MIN_SUGGESTION)
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .limit(MAX_ALTERNATIVES)
                .toList();
        List<String> alternatives = ranked.stream().map(Scored::id).toList();
        return found.map(p -> new MatchResult(p.id(), alternatives, round(score(candidate, p)), false))
                .orElseGet(() -> new MatchResult(null, alternatives, ranked.isEmpty() ? 0 : round(ranked.get(0).score()), true));
    }

    static double score(ExtractedCandidate candidate, PlaceOption option) {
        return NAME_WEIGHT * nameScore(candidate.name(), option.name())
                + LOCATION_WEIGHT * locationScore(candidate, option);
    }

    static double nameScore(String extracted, String placeName) {
        String a = TextKeys.key(extracted);
        String b = TextKeys.key(placeName);
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        if (a.equals(b)) {
            return 1;
        }
        if (a.contains(b) || b.contains(a)) {
            int shorter = Math.min(TextKeys.length(a), TextKeys.length(b));
            int longer = Math.max(TextKeys.length(a), TextKeys.length(b));
            return 0.6 + 0.3 * shorter / longer;
        }
        return 0.8 * dice(a, b);
    }

    static double locationScore(ExtractedCandidate candidate, PlaceOption option) {
        String placeText = TextKeys.key(nullToEmpty(option.address()) + " " + nullToEmpty(option.region()));
        if (placeText.isEmpty()) {
            return UNKNOWN_LOCATION;
        }
        if (candidate.address() != null) {
            if (sameBuilding(candidate, option)) {
                return 1;
            }
            List<String> areas = areaTokens(candidate.address());
            if (!areas.isEmpty()) {
                long hits = areas.stream().filter(placeText::contains).count();
                return hits == 0 ? 0 : 0.4 + 0.4 * hits / areas.size();
            }
        }
        if (candidate.region() != null) {
            return placeText.contains(regionStem(candidate.region())) ? 0.8 : 0.1;
        }
        return UNKNOWN_LOCATION;
    }

    static boolean sameBuilding(ExtractedCandidate candidate, PlaceOption option) {
        Optional<BuildingAddress> extracted = BuildingAddress.parse(candidate.address());
        Optional<BuildingAddress> stored = BuildingAddress.parse(option.address());
        return extracted.isPresent() && stored.isPresent() && extracted.get().isSameBuilding(stored.get());
    }

    private static List<String> areaTokens(String address) {
        return Arrays.stream(address.split("[\\s,()]+"))
                .filter(token -> AREA_TOKEN.matcher(token).matches())
                .map(TextKeys::key)
                .filter(key -> TextKeys.length(key) >= 2)
                .distinct()
                .toList();
    }

    private static String regionStem(String region) {
        String key = TextKeys.key(region);
        String stem = REGION_SUFFIX.matcher(key).replaceFirst("");
        return TextKeys.length(stem) >= 2 ? stem : key;
    }

    /** 두 글자 묶음(bigram) Dice 계수 */
    private static double dice(String a, String b) {
        List<String> x = bigrams(a);
        List<String> y = bigrams(b);
        if (x.isEmpty() || y.isEmpty()) {
            return 0;
        }
        List<String> rest = new ArrayList<>(y);
        int common = 0;
        for (String gram : x) {
            if (rest.remove(gram)) {
                common++;
            }
        }
        return 2.0 * common / (x.size() + y.size());
    }

    private static List<String> bigrams(String key) {
        int[] cps = key.codePoints().toArray();
        List<String> grams = new ArrayList<>();
        for (int i = 0; i + 1 < cps.length; i++) {
            grams.add(new String(cps, i, 2));
        }
        return grams;
    }

    private static double round(double score) {
        return Math.round(score * 100) / 100.0;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private record Scored(String id, double score) {
    }
}
