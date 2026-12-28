package com.pickong.placeimport.adapter.out.external.geocode;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.throttle.CallSpacer;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.dto.GeocodeResult.Status;
import com.pickong.placeimport.application.port.out.AddressGeocodePort;
import com.pickong.placeimport.domain.policy.AddressNormalizer;
import com.pickong.placeimport.domain.policy.AddressNormalizer.RoadAddress;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 행정안전부 도로명주소 API로 주소를 좌표로 바꿉니다 (무료, business.juso.go.kr).
 * <ol>
 *   <li>주소 정리 ({@link AddressNormalizer}): 층 · 호수 · 건물명을 빼고 도로명 + 건물번호(또는 지번)까지</li>
 *   <li>도로명주소 검색 API(addrLinkApi): 결과에서 한 건물을 고름 — 여러 개면 도로명 · 본번 · 부번 · 지하 여부 · 시군구가
 *       주소와 같은 결과가 정확히 하나일 때만. 그 밖에는 첫 번째를 고르지 않고 AMBIGUOUS</li>
 *   <li>좌표제공 API(addrCoordApi): 그 건물의 행정구역코드 · 도로명코드 · 지하 여부 · 본번 · 부번으로 UTM-K 좌표(entX, entY)</li>
 *   <li>{@link PostgisUtmkConverter}로 WGS84 위도 · 경도</li>
 * </ol>
 * 좌표는 건물 기준(출입구 등)이라 실제 매장 위치와 조금 다를 수 있습니다. 키가 없거나 호출이 실패하면 좌표 없이 돌려줍니다.
 */
@Component
@EnableConfigurationProperties(JusoProperties.class)
public class JusoGeocodeAdapter implements AddressGeocodePort {

    private static final Logger log = LoggerFactory.getLogger(JusoGeocodeAdapter.class);

    /** 한 번에 받을 검색 결과 수. 이보다 많이 걸리면 여러 곳이라 고르지 않습니다. */
    static final int PAGE_SIZE = 10;

    private static final String SUCCESS = "0";

    private final JusoProperties properties;
    private final JsonMapper json;
    private final PostgisUtmkConverter converter;
    private final CallSpacer spacer;
    private volatile RestClient client;

    public JusoGeocodeAdapter(JusoProperties properties, JsonMapper json, PostgisUtmkConverter converter,
                              CallSpacer spacer) {
        this.properties = properties;
        this.json = json;
        this.converter = converter;
        this.spacer = spacer;
    }

    @Override
    public GeocodeResult geocode(String address) {
        if (!properties.hasKeys()) {
            return GeocodeResult.of(Status.UNAVAILABLE);
        }
        Optional<String> keyword = AddressNormalizer.searchKeyword(address);
        if (keyword.isEmpty()) {
            return GeocodeResult.of(Status.NOT_FOUND);
        }
        try {
            SearchPage page = search(keyword.get());
            Optional<RoadAddress> road = AddressNormalizer.roadAddress(address);
            Choice choice = choose(page, road);
            if (choice.status() != Status.FOUND) {
                return GeocodeResult.of(choice.status());
            }
            Optional<double[]> utmk = coordinate(choice.address());
            if (utmk.isEmpty()) {
                return GeocodeResult.of(Status.NOT_FOUND);
            }
            return converter.toWgs84(utmk.get()[0], utmk.get()[1])
                    .map(point -> GeocodeResult.found(point, choice.address().roadAddress(),
                            road.isPresent() || AddressNormalizer.isSameLot(address, choice.address().jibunAddress())))
                    .orElseGet(() -> {
                        log.warn("좌표 변환 결과가 한국 범위 밖: {}", choice.address().roadAddress());
                        return GeocodeResult.of(Status.UNAVAILABLE);
                    });
        } catch (RestClientException | JacksonException | NumberFormatException e) {
            // 연결 실패 · 시간 초과 메시지에는 요청 URL 전체(승인키 confmKey 포함)가 들어가므로 키를 가려서 남깁니다.
            log.warn("주소 좌표 변환 실패: {} {}", e.getClass().getSimpleName(), maskKeys(e.getMessage()));
            return GeocodeResult.of(Status.UNAVAILABLE);
        }
    }

    /** 로그용: 메시지 안의 승인키(confmKey=...) 값을 가림 */
    static String maskKeys(String message) {
        return message == null ? null : message.replaceAll("confmKey=[^&\"'\\s]*", "confmKey=***");
    }

    /** 검색 결과 한 건 (좌표제공 API에 넘길 값) */
    record JusoAddress(String roadAddress, String jibunAddress, String sigungu, String road, boolean underground, int mainNo, int subNo,
                       String admCd, String rnMgtSn) {
    }

    record SearchPage(int totalCount, List<JusoAddress> results) {
    }

    record Choice(Status status, JusoAddress address) {
    }

    /**
     * 한 건물을 고릅니다. 결과가 하나뿐이어도 도로명 주소이면 도로명 · 번호가 같은지 확인해, 검색이 다른 건물로 넓혀진 경우를 거릅니다.
     * 여러 개면 같은 결과가 정확히 하나일 때만 고르고, 검색 결과가 한 페이지를 넘으면 고르지 않습니다.
     */
    static Choice choose(SearchPage page, Optional<RoadAddress> query) {
        if (page.results().isEmpty()) {
            return new Choice(Status.NOT_FOUND, null);
        }
        if (page.totalCount() > page.results().size()) {
            return new Choice(Status.AMBIGUOUS, null);
        }
        if (query.isEmpty()) {
            return page.results().size() == 1
                    ? new Choice(Status.FOUND, page.results().get(0))
                    : new Choice(Status.AMBIGUOUS, null);
        }
        List<JusoAddress> same = page.results().stream().filter(r -> sameBuilding(r, query.get())).toList();
        if (same.size() == 1) {
            return new Choice(Status.FOUND, same.get(0));
        }
        return new Choice(same.isEmpty() ? Status.NOT_FOUND : Status.AMBIGUOUS, null);
    }

    private static boolean sameBuilding(JusoAddress result, RoadAddress query) {
        return result.road().equals(query.road())
                && result.mainNo() == query.mainNo()
                && result.subNo() == query.subNo()
                && result.underground() == query.underground()
                && (query.sigungu() == null || result.sigungu().contains(query.sigungu()));
    }

    private SearchPage search(String keyword) {
        String body = client().get()
                .uri(b -> b.path("/addrlink/addrLinkApi.do")
                        .queryParam("confmKey", "{key}")
                        .queryParam("currentPage", 1)
                        .queryParam("countPerPage", PAGE_SIZE)
                        .queryParam("keyword", "{keyword}")
                        .queryParam("resultType", "json")
                        .build(Map.of("key", properties.searchKey(), "keyword", keyword)))
                .retrieve()
                .body(String.class);
        return parseSearch(body);
    }

    SearchPage parseSearch(String body) {
        JsonNode results = json.readTree(body).path("results");
        requireSuccess(results, "주소 검색");
        List<JusoAddress> addresses = new ArrayList<>();
        for (JsonNode juso : results.path("juso")) {
            addresses.add(new JusoAddress(
                    juso.path("roadAddrPart1").asString(juso.path("roadAddr").asString("")),
                    juso.path("jibunAddr").asString(""),
                    juso.path("sggNm").asString(""),
                    juso.path("rn").asString(""),
                    "1".equals(juso.path("udrtYn").asString("0")),
                    Integer.parseInt(juso.path("buldMnnm").asString("0")),
                    Integer.parseInt(juso.path("buldSlno").asString("0")),
                    juso.path("admCd").asString(""),
                    juso.path("rnMgtSn").asString("")));
        }
        return new SearchPage(Integer.parseInt(results.path("common").path("totalCount").asString("0")), addresses);
    }

    /** 좌표제공 API. 좌표가 하나로 정해지지 않으면 빈 값 */
    private Optional<double[]> coordinate(JusoAddress address) {
        waitForCoordSlot();
        String body = client().get()
                .uri(b -> b.path("/addrlink/addrCoordApi.do")
                        .queryParam("confmKey", "{key}")
                        .queryParam("admCd", address.admCd())
                        .queryParam("rnMgtSn", address.rnMgtSn())
                        .queryParam("udrtYn", address.underground() ? "1" : "0")
                        .queryParam("buldMnnm", address.mainNo())
                        .queryParam("buldSlno", address.subNo())
                        .queryParam("resultType", "json")
                        .build(Map.of("key", properties.coordKey())))
                .retrieve()
                .body(String.class);
        return parseCoordinate(body);
    }

    Optional<double[]> parseCoordinate(String body) {
        JsonNode results = json.readTree(body).path("results");
        requireSuccess(results, "좌표제공");
        List<double[]> points = new ArrayList<>();
        for (JsonNode juso : results.path("juso")) {
            String x = juso.path("entX").asString("");
            String y = juso.path("entY").asString("");
            if (!x.isBlank() && !y.isBlank()) {
                points.add(new double[] {Double.parseDouble(x), Double.parseDouble(y)});
            }
        }
        if (points.isEmpty()) {
            return Optional.empty();
        }
        double[] first = points.get(0);
        // 같은 건물인데 좌표가 여러 개면(1m 넘게 다르면) 어느 쪽인지 알 수 없으므로 쓰지 않습니다.
        boolean same = points.stream().allMatch(p -> Math.abs(p[0] - first[0]) <= 1 && Math.abs(p[1] - first[1]) <= 1);
        return same ? Optional.of(first) : Optional.empty();
    }

    private static void requireSuccess(JsonNode results, String api) {
        JsonNode common = results.path("common");
        String code = common.path("errorCode").asString("");
        if (!SUCCESS.equals(code)) {
            throw new RestClientException(api + " API 오류 " + code + ": " + common.path("errorMessage").asString(""));
        }
    }

    /**
     * 좌표제공 API는 짧은 시간에 많이 부르면 막히므로 호출 사이 간격을 둡니다. 한도가 승인키마다 걸릴 수 있어
     * 승인키 값을 키로 삼아, 같은 키를 쓰는 주소로 위치 찾기(place의 {@code JusoAddressAdapter})와 간격을 함께 지킵니다.
     */
    private void waitForCoordSlot() {
        try {
            spacer.await(coordSpacingKey(properties.coordKey()), properties.coordInterval());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RestClientException("좌표제공 API 대기 중 중단됨");
        }
    }

    /** place의 {@code JusoAddressAdapter.coordSpacingKey}와 같은 규칙이어야 합니다. */
    static String coordSpacingKey(String coordKey) {
        return "juso-coord:" + coordKey;
    }

    private RestClient client() {
        RestClient current = client;
        if (current == null) {
            synchronized (this) {
                current = client;
                if (current == null) {
                    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                            HttpClient.newBuilder().connectTimeout(properties.timeout()).build());
                    factory.setReadTimeout(properties.timeout());
                    current = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
                    client = current;
                }
            }
        }
        return current;
    }
}
