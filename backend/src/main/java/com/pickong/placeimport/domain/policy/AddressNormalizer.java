package com.pickong.placeimport.domain.policy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 본문에서 뽑은 주소를 주소 검색 API에 넣을 수 있게 정리합니다. 층 · 호수 · 건물명 · 괄호 설명은 검색을 방해하므로
 * 도로명 + 건물번호(또는 동 · 리 + 지번)까지만 남깁니다.
 * <pre>
 * 서울특별시 강남구 테헤란로1길 42 B1층 1호       → 서울특별시 강남구 테헤란로1길 42
 * 서울 성동구 연무장17길 5 3.5층 (와니타)         → 서울 성동구 연무장17길 5
 * 서울 강남구 테헤란로 지하 123                  → 서울 강남구 테헤란로 지하 123
 * 서울 성동구 성수동2가 300-1 2층               → 서울 성동구 성수동2가 300-1
 * </pre>
 * 도로명 · 지번 번호를 찾지 못하면(동네 이름만 있는 등) 검색하지 않습니다. 여러 곳에 걸리는 검색을 막기 위해서입니다.
 */
public final class AddressNormalizer {

    /** 도로명: …로 · …길 (예: 테헤란로1길, 강남대로102길, 서초대로) */
    private static final Pattern ROAD = Pattern.compile("^[가-힣A-Za-z0-9.·]+(?:로|길)$");
    /** 지번 주소의 동 · 리 · 가 (예: 성수동2가, 역삼동, 금곡리) */
    private static final Pattern LOT_AREA = Pattern.compile("^[가-힣A-Za-z0-9]+(?:동|리|가)$");
    /** 건물번호 · 지번: 42, 9-13, 300-1, 산12-3 (뒤에 붙은 쉼표 · 번지 등은 무시) */
    private static final Pattern NUMBER = Pattern.compile("^(산)?(\\d{1,5})(?:-(\\d{1,5}))?(?:번지)?[,.]?$");
    private static final Pattern SIGUNGU = Pattern.compile("^[가-힣]+(?:시|군|구)$");
    /** 괄호 설명과 주소 검색에 쓰지 않는 문자 (검색 API는 특수문자를 받지 않음) */
    private static final Pattern BRACKETS = Pattern.compile("[(\\[{][^)\\]}]*[)\\]}]");
    private static final Pattern NOT_ADDRESS_CHAR = Pattern.compile("[^가-힣A-Za-z0-9.·,\\-\\s]");

    private AddressNormalizer() {
    }

    /**
     * 도로명 주소의 건물을 가리키는 값. 검색 결과가 여러 개일 때 이 값과 같은 결과만 고릅니다.
     *
     * @param sigungu 시 · 군 · 구 (예: 강남구). 주소에 없으면 null
     * @param road    도로명 (예: 테헤란로1길)
     * @param subNo   건물 부번. 없으면 0
     */
    public record RoadAddress(String sigungu, String road, boolean underground, int mainNo, int subNo) {
    }

    /** 주소 검색 API에 넣을 검색어. 도로명 · 지번 번호가 없으면 빈 값 */
    public static Optional<String> searchKeyword(String address) {
        List<String> tokens = tokens(address);
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (ROAD.matcher(token).matches()) {
                int numberAt = i + 1;
                boolean underground = numberAt < tokens.size() && tokens.get(numberAt).equals("지하");
                if (underground) {
                    numberAt++;
                }
                Optional<String> number = number(tokens, numberAt);
                if (number.isPresent()) {
                    List<String> keyword = new ArrayList<>(tokens.subList(0, i + 1));
                    if (underground) {
                        keyword.add("지하");
                    }
                    keyword.add(number.get());
                    return Optional.of(String.join(" ", keyword));
                }
            }
            if (LOT_AREA.matcher(token).matches()) {
                Optional<String> number = number(tokens, i + 1);
                if (number.isPresent()) {
                    List<String> keyword = new ArrayList<>(tokens.subList(0, i + 1));
                    keyword.add(number.get());
                    return Optional.of(String.join(" ", keyword));
                }
            }
        }
        return Optional.empty();
    }

    /** 도로명 주소이면 도로명 · 건물번호. 지번 주소이거나 번호가 없으면 빈 값 */
    public static Optional<RoadAddress> roadAddress(String address) {
        List<String> tokens = tokens(address);
        for (int i = 0; i < tokens.size(); i++) {
            if (!ROAD.matcher(tokens.get(i)).matches()) {
                continue;
            }
            int numberAt = i + 1;
            boolean underground = numberAt < tokens.size() && tokens.get(numberAt).equals("지하");
            if (underground) {
                numberAt++;
            }
            if (numberAt >= tokens.size()) {
                continue;
            }
            Matcher m = NUMBER.matcher(tokens.get(numberAt));
            if (!m.matches() || m.group(1) != null) {
                continue;
            }
            String sigungu = null;
            for (int j = i - 1; j >= 0; j--) {
                if (SIGUNGU.matcher(tokens.get(j)).matches() && !tokens.get(j).endsWith("특별시")
                        && !tokens.get(j).endsWith("광역시") && !tokens.get(j).endsWith("자치시")) {
                    sigungu = tokens.get(j);
                    break;
                }
            }
            return Optional.of(new RoadAddress(sigungu, tokens.get(i), underground,
                    Integer.parseInt(m.group(2)), m.group(3) == null ? 0 : Integer.parseInt(m.group(3))));
        }
        return Optional.empty();
    }

    /**
     * 본문의 지번주소(query)와 검색 결과의 지번주소가 같은 땅을 가리키는지. 동 · 리 이름과 번지가 같고, query에 적힌 시도 · 시군구가
     * 결과에도 있어야 합니다. 도로명주소이거나 번지가 없으면 false
     */
    public static boolean isSameLot(String query, String result) {
        if (roadAddress(query).isPresent()) {
            return false;
        }
        List<String> a = searchKeyword(query).map(AddressNormalizer::tokens).orElse(List.of());
        List<String> b = searchKeyword(result).map(AddressNormalizer::tokens).orElse(List.of());
        if (a.size() < 2 || b.size() < 2) {
            return false;
        }
        return a.subList(a.size() - 2, a.size()).equals(b.subList(b.size() - 2, b.size()))
                && a.subList(0, a.size() - 2).stream().allMatch(region -> b.stream().anyMatch(t -> t.startsWith(region)));
    }

    private static Optional<String> number(List<String> tokens, int at) {
        if (at >= tokens.size()) {
            return Optional.empty();
        }
        Matcher m = NUMBER.matcher(tokens.get(at));
        if (!m.matches()) {
            return Optional.empty();
        }
        String number = (m.group(1) == null ? "" : "산") + m.group(2) + (m.group(3) == null ? "" : "-" + m.group(3));
        return Optional.of(number);
    }

    private static List<String> tokens(String address) {
        if (address == null || address.isBlank()) {
            return List.of();
        }
        String cleaned = NOT_ADDRESS_CHAR.matcher(BRACKETS.matcher(address).replaceAll(" ")).replaceAll(" ");
        List<String> tokens = new ArrayList<>();
        for (String token : cleaned.strip().split("\\s+")) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
