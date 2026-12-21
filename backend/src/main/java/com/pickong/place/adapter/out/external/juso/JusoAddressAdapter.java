package com.pickong.place.adapter.out.external.juso;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.error.BusinessException;
import com.pickong.common.throttle.CallSpacer;
import com.pickong.place.application.dto.AddressCandidate;
import com.pickong.place.application.dto.AddressSearchResult;
import com.pickong.place.application.port.out.AddressDirectoryPort;
import com.pickong.place.domain.PlaceErrorCode;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 행정안전부 도로명주소 API로 주소를 찾고 좌표를 받습니다 (#629, 무료, business.juso.go.kr).
 * <ol>
 *   <li>검색(addrLinkApi): 검색어에 맞는 주소 목록. 각 주소의 행정구역코드 · 도로명코드 · 지하 여부 · 본번 · 부번을 주소 id로 묶어 돌려줍니다</li>
 *   <li>좌표(addrCoordApi): 사용자가 고른 주소 id 하나로 UTM-K 좌표(entX, entY)를 받아 {@link UtmkConverter}로 WGS84로 바꿉니다</li>
 * </ol>
 * 좌표는 건물 기준(출입구 등)이라 화면은 지도를 옮기기만 하고 사용자가 핀을 맞춥니다.
 */
@Component
@EnableConfigurationProperties(JusoAddressProperties.class)
public class JusoAddressAdapter implements AddressDirectoryPort {

    private static final Logger log = LoggerFactory.getLogger(JusoAddressAdapter.class);

    private static final String SUCCESS = "0";

    /** 시도 이름만 넣음(E0006) · 결과가 너무 많음(E0015): 더 자세히 입력하라고 안내 */
    private static final Set<String> TOO_BROAD = Set.of("E0006", "E0015");

    /** 검색어 형식 때문에 거절됨(빈 검색어 · 한 글자 · 너무 김 · 특수문자 등): 결과 없음으로 봄 */
    private static final Set<String> NO_RESULT = Set.of("E0005", "E0008", "E0009", "E0010", "E0011", "E0012", "E0013");

    /** 주소 id: 행정구역코드(10) - 도로명코드(12) - 지하 여부(0 · 1) - 건물 본번 - 건물 부번 */
    private static final Pattern ADDRESS_ID = Pattern.compile("^(\\d{10})-(\\d{12})-([01])-(\\d{1,5})-(\\d{1,5})$");

    private final JusoAddressProperties properties;
    private final JsonMapper json;
    private final UtmkConverter converter;
    private final CallSpacer spacer;
    private volatile RestClient client;

    public JusoAddressAdapter(JusoAddressProperties properties, JsonMapper json, UtmkConverter converter,
                              CallSpacer spacer) {
        this.properties = properties;
        this.json = json;
        this.converter = converter;
        this.spacer = spacer;
    }

    @Override
    public AddressSearchResult search(String keyword, int size) {
        if (properties.searchKey().isEmpty()) {
            throw new BusinessException(PlaceErrorCode.ADDRESS_SEARCH_UNAVAILABLE);
        }
        try {
            String body = client().get()
                    .uri(b -> b.path("/addrlink/addrLinkApi.do")
                            .queryParam("confmKey", "{key}")
                            .queryParam("currentPage", 1)
                            .queryParam("countPerPage", size)
                            .queryParam("keyword", "{keyword}")
                            .queryParam("resultType", "json")
                            .build(Map.of("key", properties.searchKey(), "keyword", keyword)))
                    .retrieve()
                    .body(String.class);
            return parseSearch(body);
        } catch (RestClientException | JacksonException | NumberFormatException e) {
            throw unavailable("주소 검색", e);
        }
    }

    AddressSearchResult parseSearch(String body) {
        JsonNode results = json.readTree(body).path("results");
        String code = results.path("common").path("errorCode").asString("");
        if (TOO_BROAD.contains(code)) {
            throw new BusinessException(PlaceErrorCode.ADDRESS_QUERY_TOO_BROAD);
        }
        if (NO_RESULT.contains(code)) {
            return AddressSearchResult.empty();
        }
        requireSuccess(results, "주소 검색");
        List<AddressCandidate> addresses = new ArrayList<>();
        for (JsonNode juso : results.path("juso")) {
            addresses.add(new AddressCandidate(
                    addressId(juso),
                    juso.path("roadAddrPart1").asString(juso.path("roadAddr").asString("")).strip(),
                    juso.path("jibunAddr").asString("").strip(),
                    blankToNull(juso.path("bdNm").asString("")),
                    juso.path("zipNo").asString("").strip()));
        }
        return new AddressSearchResult(addresses, Integer.parseInt(results.path("common").path("totalCount").asString("0")));
    }

    private static String addressId(JsonNode juso) {
        return String.join("-",
                juso.path("admCd").asString(""),
                juso.path("rnMgtSn").asString(""),
                juso.path("udrtYn").asString("0"),
                juso.path("buldMnnm").asString("0"),
                juso.path("buldSlno").asString("0"));
    }

    @Override
    public Optional<GeoPoint> locate(String addressId) {
        Matcher id = ADDRESS_ID.matcher(addressId);
        if (!id.matches()) {
            return Optional.empty();
        }
        if (properties.coordKey().isEmpty()) {
            throw new BusinessException(PlaceErrorCode.ADDRESS_SEARCH_UNAVAILABLE);
        }
        try {
            waitForCoordSlot();
            String body = client().get()
                    .uri(b -> b.path("/addrlink/addrCoordApi.do")
                            .queryParam("confmKey", "{key}")
                            .queryParam("admCd", id.group(1))
                            .queryParam("rnMgtSn", id.group(2))
                            .queryParam("udrtYn", id.group(3))
                            .queryParam("buldMnnm", id.group(4))
                            .queryParam("buldSlno", id.group(5))
                            .queryParam("resultType", "json")
                            .build(Map.of("key", properties.coordKey())))
                    .retrieve()
                    .body(String.class);
            Optional<double[]> utmk = parseCoordinate(body);
            if (utmk.isEmpty()) {
                return Optional.empty();
            }
            Optional<GeoPoint> point = converter.toWgs84(utmk.get()[0], utmk.get()[1]);
            if (point.isEmpty()) {
                log.warn("주소 좌표 변환 결과가 한국 범위 밖: {}", addressId);
            }
            return point;
        } catch (RestClientException | JacksonException | NumberFormatException e) {
            throw unavailable("좌표제공", e);
        } catch (DataAccessException e) {
            // 좌표계 변환은 PostGIS가 하므로 DB 연결 · SQL 실패도 주소 검색을 쓸 수 없는 것으로 봅니다(500이 아니라 503).
            throw unavailable("좌표 변환", e);
        }
    }

    /** 좌표가 하나로 정해지지 않으면 빈 값 (같은 건물인데 1m 넘게 다른 좌표가 여러 개) */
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

    private static BusinessException unavailable(String api, Exception e) {
        // 연결 실패 · 시간 초과 메시지에는 요청 URL 전체(승인키 confmKey 포함)가 들어가므로 키를 가려서 남깁니다.
        log.warn("{} 실패: {} {}", api, e.getClass().getSimpleName(), maskKeys(e.getMessage()));
        return new BusinessException(PlaceErrorCode.ADDRESS_SEARCH_UNAVAILABLE);
    }

    /** 로그용: 메시지 안의 승인키(confmKey=...) 값을 가림 */
    static String maskKeys(String message) {
        return message == null ? null : message.replaceAll("confmKey=[^&\"'\\s]*", "confmKey=***");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * 좌표제공 API는 짧은 시간에 많이 부르면 막히므로 호출 사이 간격을 둡니다. 한도가 승인키마다 걸릴 수 있어
     * 승인키 값을 키로 삼아, 같은 키를 쓰는 링크 가져오기({@code JusoGeocodeAdapter})와 간격을 함께 지킵니다.
     */
    private void waitForCoordSlot() {
        try {
            spacer.await(coordSpacingKey(properties.coordKey()), properties.coordInterval());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RestClientException("좌표제공 API 대기 중 중단됨");
        }
    }

    /** {@code JusoGeocodeAdapter.coordSpacingKey}와 같은 규칙이어야 합니다. */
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
