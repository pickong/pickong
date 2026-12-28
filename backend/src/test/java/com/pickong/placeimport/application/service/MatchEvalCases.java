package com.pickong.placeimport.application.service;

import com.pickong.placeimport.application.service.MatchEvalDatabase.PlaceNames;
import com.pickong.placeimport.application.service.MatchEvalDatabase.Store;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 상가 데이터에서 만드는 평가 입력. 난수 씨앗이 고정이고 원본이 상가업소번호 순서라, 같은 CSV면 언제나 같은 입력입니다.
 * <p>주소는 Gemini 프롬프트(v1)가 요구하는 "서울 성동구 연무장길 12" 형식을 기본으로 합니다.
 * <p><b>한계:</b> 입력과 정답이 같은 원천에서 나와 실제 블로그보다 쉽습니다. 규칙 비교 · 회귀 확인용이고,
 * 최종 판단은 사람이 정답을 단 블로그 세트로 합니다.
 */
final class MatchEvalCases {

    private static final long SEED = 20261224L;

    /** 이전 분석(1,443곳)과 같은 14개 브랜드 */
    static final List<String> BRANDS = List.of("스타벅스", "메가엠지씨커피", "빽다방", "투썸플레이스", "파리바게뜨", "컴포즈커피",
            "올리브영", "본죽", "맥도날드", "배스킨라빈스", "교촌치킨", "이디야커피", "다이소", "성심당");

    /** 규칙을 조정할 때 보는 세트와, 조정이 끝난 뒤에만 보는 세트 */
    enum Split { TUNE, HOLDOUT }

    /**
     * @param answerInDb false면 정답 장소를 지운 상태에서 매칭합니다(DB에 없는 장소 · 폐업 장소)
     */
    record Case(String scenario, Split split, boolean answerInDb, ExtractedCandidate input, Store answer) {
    }

    private MatchEvalCases() {
    }

    static List<Case> create(List<Store> stores, int sampleSize) {
        List<Case> cases = new ArrayList<>();

        record BrandStore(String brand, Store store) {
        }
        List<BrandStore> brandStores = BRANDS.stream()
                .flatMap(b -> stores.stream()
                        .filter(s -> PlaceNames.compact(s.name()).contains(PlaceNames.compact(b)))
                        .map(s -> new BrandStore(b, s)))
                .toList();
        for (BrandStore bs : brandStores) {
            Store s = bs.store();
            both(cases, "브랜드명 + 주소", bs.brand(), s, input(bs.brand(), promptAddress(s), null));
            both(cases, "브랜드명 + 시군구까지", bs.brand(), s, input(bs.brand(), district(s), null));
            both(cases, "브랜드명 + 동네만", bs.brand(), s, input(bs.brand(), null, s.legalDong()));
            both(cases, "브랜드명 + 지점명 + 주소", bs.brand(), s, input(s.name(), promptAddress(s), null));
        }

        List<Store> random = sample(stores, sampleSize, 0);
        eachBoth(cases, "이름 + 주소", random, s -> input(s.name(), promptAddress(s), null));
        eachBoth(cases, "이름만", random, s -> input(s.name(), null, null));
        eachBoth(cases, "이름 + 동네만", random, s -> input(s.name(), null, s.legalDong()));
        eachBoth(cases, "이름 + 시군구까지", random, s -> input(s.name(), district(s), null));
        each(cases, "이름 + 도로명까지(번호 없음)", random, s -> input(s.name(), promptAddress(s).replaceFirst("\\s(지하 )?[\\d-]+$", ""), null));
        each(cases, "이름 + 주소(서울특별시 표기)", random, s -> input(s.name(), s.address(), null));
        each(cases, "이름 + 지번 주소", random, s -> input(s.name(), shortSido(s.lotAddress()), null));
        each(cases, "이름 + 주소 + 층 · 호수", random, s -> input(s.name(), promptAddress(s) + " 2층 201호", null));

        Random random1 = new Random(SEED + 1);
        eachBoth(cases, "띄어쓰기 다름 + 주소", random, s -> input(respace(s.name(), random1), promptAddress(s), null));
        List<Store> longer = sample(stores.stream().filter(s -> PlaceNames.compact(s.name()).length() >= 4).toList(), sampleSize, 2);
        eachBoth(cases, "부호가 낌(·) + 주소", longer, s -> input(insertDot(s.name()), promptAddress(s), null));
        Random random3 = new Random(SEED + 3);
        eachBoth(cases, "오타(모음 하나) + 주소", longer.stream().filter(s -> hasSyllable(s.name())).toList(),
                s -> input(typo(s.name(), random3), promptAddress(s), null));

        // 본문의 주소가 틀렸거나, 이전해서 DB의 주소가 옛 주소인 경우: 이름은 맞고 주소는 다른 건물
        List<Store> shifted = new ArrayList<>(random);
        Collections.rotate(shifted, 1);
        Map<String, Store> otherAddress = new java.util.HashMap<>();
        for (int i = 0; i < random.size(); i++) {
            otherAddress.put(random.get(i).bizId(), shifted.get(i));
        }
        each(cases, "이름 + 틀린 주소(이전 포함)", random, s -> input(s.name(), promptAddress(otherAddress.get(s.bizId())), null));

        Map<String, Long> perAddress = stores.stream().collect(Collectors.groupingBy(Store::address, Collectors.counting()));
        eachBoth(cases, "10곳 이상 있는 건물 + 주소",
                sample(stores.stream().filter(s -> perAddress.get(s.address()) >= 10).toList(), sampleSize, 4),
                s -> input(s.name(), promptAddress(s), null));

        Map<String, Long> addressesPerName = stores.stream().collect(Collectors.groupingBy(
                s -> PlaceNames.compact(s.name()), Collectors.mapping(Store::address, Collectors.collectingAndThen(
                        Collectors.toSet(), set -> (long) set.size()))));
        List<Store> sameName = sample(stores.stream()
                .filter(s -> addressesPerName.get(PlaceNames.compact(s.name())) >= 2).toList(), sampleSize, 5);
        eachBoth(cases, "같은 이름이 여러 곳 + 주소", sameName, s -> input(s.name(), promptAddress(s), null));
        eachBoth(cases, "같은 이름이 여러 곳 + 시군구까지", sameName, s -> input(s.name(), district(s), null));

        eachBoth(cases, "두 글자 이름 + 주소",
                sample(stores.stream().filter(s -> PlaceNames.compact(s.name()).length() == 2).toList(), sampleSize, 6),
                s -> input(s.name(), promptAddress(s), null));
        return cases;
    }

    /**
     * 기존 상황이 재지 못하는 입력. 단계 사이의 비교가 흔들리지 않게 {@link #create}의 합계에 섞지 않고 따로 집계합니다.
     */
    static List<Case> extra(List<Store> stores, int sampleSize) {
        List<Case> cases = new ArrayList<>();
        eachBoth(cases, "이름 + 지번 주소", sample(stores, sampleSize, 0), s -> input(s.name(), shortSido(s.lotAddress()), null));
        for (String brand : BRANDS) {
            String key = PlaceNames.compact(brand);
            for (Store s : stores) {
                String name = PlaceNames.compact(s.name());
                int at = name.indexOf(key);
                if (at < 0) {
                    continue;
                }
                both(cases, "브랜드명 + 지번 주소", brand, s, input(brand, shortSido(s.lotAddress()), null));
                // "씨제이올리브영 강남점" → "올리브영강남점": 블로그에는 운영 법인 이름을 쓰지 않음
                if (at > 0 && name.endsWith("점") && name.length() > at + key.length() + 1) {
                    both(cases, "법인명 뺀 브랜드 + 지점명 + 주소", brand, s, input(name.substring(at), promptAddress(s), null));
                }
            }
        }

        // 규칙을 만들 때 본 14개 브랜드 말고도 통하는지: 지점명 열이 따로 있는 상호가 5개 건물 이상
        stores.stream()
                .filter(s -> !s.name().equals(s.storeName()) && s.name().endsWith("점") && s.storeName().length() >= 2)
                .filter(s -> BRANDS.stream().noneMatch(b -> PlaceNames.compact(s.name()).contains(PlaceNames.compact(b))))
                .collect(Collectors.groupingBy(Store::storeName, java.util.TreeMap::new, Collectors.toList()))
                .values().stream()
                .filter(chain -> chain.stream().map(Store::address).distinct().count() >= 5)
                .forEach(chain -> eachBoth(cases, "다른 체인 상호 + 주소", chain, s -> input(s.storeName(), promptAddress(s), null)));

        // DB에는 상호만 있고 본문에는 지점명까지 적은 경우 ("김밥천국" ← "김밥천국 역삼점")
        Map<String, Long> addressesPerName = stores.stream().collect(Collectors.groupingBy(
                s -> PlaceNames.compact(s.name()), Collectors.mapping(Store::address, Collectors.collectingAndThen(
                        Collectors.toSet(), set -> (long) set.size()))));
        eachBoth(cases, "DB에 지점명 없는 체인 + 지점명 + 주소", stores.stream()
                        .filter(s -> !s.name().endsWith("점") && addressesPerName.get(PlaceNames.compact(s.name())) >= 4).toList(),
                s -> input(s.name() + " " + s.legalDong().replaceFirst("(\\d+가)?동$", "") + "점", promptAddress(s), null));
        return cases;
    }

    static List<Store> sample(List<Store> from, int size, int salt) {
        List<Store> shuffled = new ArrayList<>(from);
        Collections.shuffle(shuffled, new Random(SEED + 100 + salt));
        return List.copyOf(shuffled.subList(0, Math.min(size, shuffled.size())));
    }

    /** "서울특별시 …" → "서울 …" (프롬프트가 요구하는 짧은 시도) */
    static String promptAddress(Store s) {
        return shortSido(s.address());
    }

    static String shortSido(String address) {
        return address.replaceFirst("^(서울|대전)(특별시|광역시)", "$1");
    }

    private static String district(Store s) {
        return promptAddress(s).replaceFirst("^(\\S+ \\S+).*$", "$1");
    }

    private static ExtractedCandidate input(String name, String address, String region) {
        return new ExtractedCandidate(name, address, region, null);
    }

    private static void eachBoth(List<Case> cases, String scenario, List<Store> from, Function<Store, ExtractedCandidate> input) {
        from.forEach(s -> both(cases, scenario, s.storeName(), s, input.apply(s)));
    }

    private static void each(List<Case> cases, String scenario, List<Store> from, Function<Store, ExtractedCandidate> input) {
        from.forEach(s -> cases.add(new Case(scenario, split(s.storeName()), true, input.apply(s), s)));
    }

    private static void both(List<Case> cases, String scenario, String group, Store s, ExtractedCandidate input) {
        cases.add(new Case(scenario, split(group), true, input, s));
        cases.add(new Case(scenario, split(group), false, input, s));
    }

    /** 행이 아니라 상호 단위로 나눠, 같은 브랜드가 두 세트에 함께 들어가지 않게 합니다 (약 7:3). */
    static Split split(String group) {
        return Math.floorMod(PlaceNames.compact(group).hashCode() * 31, 10) < 7 ? Split.TUNE : Split.HOLDOUT;
    }

    private static String respace(String name, Random random) {
        String compact = name.replaceAll("\\s", "");
        if (compact.length() < 2) {
            return compact;
        }
        int at = 1 + random.nextInt(compact.length() - 1);
        return compact.substring(0, at) + " " + compact.substring(at);
    }

    private static String insertDot(String name) {
        int at = name.length() / 2;
        return name.substring(0, at) + "·" + name.substring(at);
    }

    private static boolean hasSyllable(String name) {
        return name.codePoints().anyMatch(MatchEvalCases::isSyllable);
    }

    private static boolean isSyllable(int c) {
        return c >= 0xAC00 && c <= 0xD7A3;
    }

    /** 한글 한 글자의 모음을 옆 모음으로 바꿉니다. */
    private static String typo(String name, Random random) {
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < name.length(); i++) {
            if (isSyllable(name.charAt(i))) {
                at.add(i);
            }
        }
        int i = at.get(random.nextInt(at.size()));
        int s = name.charAt(i) - 0xAC00;
        int vowel = (s / 28) % 21;
        int changed = (s / 588) * 588 + ((vowel + 1) % 21) * 28 + s % 28;
        return Normalizer.normalize(name.substring(0, i) + (char) (0xAC00 + changed) + name.substring(i + 1), Normalizer.Form.NFC);
    }
}
