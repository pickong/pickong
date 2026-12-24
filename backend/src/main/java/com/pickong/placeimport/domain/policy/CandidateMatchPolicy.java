package com.pickong.placeimport.domain.policy;

import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import com.pickong.placeimport.domain.vo.MatchResult;
import com.pickong.placeimport.domain.vo.PlaceOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 추출한 후보와 우리 DB 장소의 일치도(0~1)를 계산해, 자동으로 고를 장소와 사용자가 확인해야 할 후보를 나눕니다.
 * <p>일치도 = 이름 0.6 + 위치 0.4
 * <ul>
 *   <li>이름: 공백 · 부호를 뺀 이름이 같으면 1, 한쪽이 다른 쪽을 포함하면 0.6~0.9(길이가 비슷할수록 높음),
 *       아니면 두 글자 묶음 유사도 × 0.8</li>
 *   <li>위치: 같은 건물({@link BuildingAddress})이면 1, 주소의 구 · 동 · 길 이름이 일부 겹치면 0.4~0.8, 하나도 안 겹치면 0.
 *       주소가 없고 동네 이름만 있으면 포함 0.8 · 아니면 0.1. 비교할 위치 정보가 없으면 0.5</li>
 * </ul>
 * 가장 비슷한 장소가 <b>같은 건물</b>이고, 일치도가 0.7 이상이고, 두 번째 장소와 0.05 넘게 차이 나면 자동으로 고릅니다.
 * 아니면 "확인 필요"로 두고 비슷한 장소를 보여 줍니다. 주소가 다를 때뿐 아니라 주소가 없거나 도로명 · 건물번호까지 없어서
 * 비교할 수 없을 때도 고르지 않습니다. 이름이 같은 다른 지점을 틀리게 저장하는 것보다 한 번 확인받는 쪽이 낫기 때문입니다.
 */
public final class CandidateMatchPolicy {

    public static final double CONFIRM_THRESHOLD = 0.7;

    /** 이보다 낮은 장소는 비슷한 장소로도 보여 주지 않습니다. */
    static final double MIN_SUGGESTION = 0.5;

    /** 1등과 2등 차이가 이 이하면 어느 쪽인지 알 수 없다고 봅니다. */
    static final double AMBIGUITY_GAP = 0.05;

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

    public static MatchResult match(ExtractedCandidate candidate, List<PlaceOption> options) {
        List<Scored> ranked = options.stream()
                .map(option -> new Scored(option.id(), score(candidate, option), sameBuilding(candidate, option)))
                .filter(s -> s.score() >= MIN_SUGGESTION)
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .toList();
        ranked = distinct(ranked);
        if (ranked.isEmpty()) {
            return new MatchResult(null, List.of(), 0, true);
        }
        Scored best = ranked.get(0);
        boolean ambiguous = ranked.size() > 1 && ranked.get(1).score() >= best.score() - AMBIGUITY_GAP;
        double confidence = round(best.score());
        if (best.sameBuilding() && best.score() >= CONFIRM_THRESHOLD && !ambiguous) {
            return new MatchResult(best.id(), ids(ranked.subList(1, Math.min(ranked.size(), 1 + MAX_ALTERNATIVES))),
                    confidence, false);
        }
        return new MatchResult(null, ids(ranked.subList(0, Math.min(ranked.size(), MAX_ALTERNATIVES))), confidence, true);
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

    private static boolean sameBuilding(ExtractedCandidate candidate, PlaceOption option) {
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

    private static List<Scored> distinct(List<Scored> ranked) {
        Set<String> seen = new HashSet<>();
        return ranked.stream().filter(s -> seen.add(s.id())).toList();
    }

    private static List<String> ids(List<Scored> scored) {
        return scored.stream().map(Scored::id).toList();
    }

    private static double round(double score) {
        return Math.round(score * 100) / 100.0;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private record Scored(String id, double score, boolean sameBuilding) {
    }
}
