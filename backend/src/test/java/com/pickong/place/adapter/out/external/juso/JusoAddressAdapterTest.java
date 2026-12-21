package com.pickong.place.adapter.out.external.juso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.error.BusinessException;
import com.pickong.common.error.GlobalExceptionHandler;
import com.pickong.common.throttle.CallSpacer;
import com.pickong.place.adapter.in.web.AddressSearchController;
import com.pickong.place.application.dto.AddressCandidate;
import com.pickong.place.application.dto.AddressSearchResult;
import com.pickong.place.application.service.AddressSearchService;
import com.pickong.place.domain.PlaceErrorCode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * 행정안전부 API 응답을 흉내 내는 로컬 HTTP 서버로 주소 검색 · 좌표 흐름을 확인합니다. 실제 API는 부르지 않습니다.
 * 좌표계 변환(PostGIS)은 받은 UTM-K 좌표를 그대로 넘기는지만 봅니다.
 */
class JusoAddressAdapterTest {

    private static final String ADDRESS_ID = "1120011500-112003100001-0-83-21";

    private HttpServer server;
    private String searchResponse;
    private String coordResponse;
    private final List<String> requests = new ArrayList<>();
    private final List<double[]> converted = new ArrayList<>();
    private Optional<GeoPoint> convertResult = Optional.of(new GeoPoint(37.5612, 127.0371));
    private RuntimeException convertFailure;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/addrlink/addrLinkApi.do", exchange -> respond(exchange, searchResponse));
        server.createContext("/addrlink/addrCoordApi.do", exchange -> respond(exchange, coordResponse));
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    @DisplayName("검색 결과를 도로명 · 지번 · 건물 이름 · 우편번호와 좌표용 주소 id로 돌려줌")
    void search() {
        searchResponse = search("0", 12,
                juso("서울특별시 성동구 왕십리로 83-21", "서울특별시 성동구 성수동1가 685-696", "아크로 서울포레스트", "04769"),
                juso("서울특별시 성동구 왕십리로 83", "서울특별시 성동구 성수동1가 685-700", "", "04770"));

        AddressSearchResult result = adapter("search-key", "coord-key").search("왕십리로 83", 10);

        assertThat(result.totalCount()).isEqualTo(12);
        assertThat(result.addresses()).containsExactly(
                new AddressCandidate(ADDRESS_ID, "서울특별시 성동구 왕십리로 83-21", "서울특별시 성동구 성수동1가 685-696",
                        "아크로 서울포레스트", "04769"),
                new AddressCandidate(ADDRESS_ID, "서울특별시 성동구 왕십리로 83", "서울특별시 성동구 성수동1가 685-700",
                        null, "04770"));
        assertThat(requests.get(0)).contains("confmKey=search-key", "countPerPage=10", "keyword=왕십리로 83&");
    }

    @Test
    @DisplayName("시도 이름만 넣었거나(E0006) 결과가 너무 많으면(E0015) 더 자세히 입력하라는 오류")
    void tooBroad() {
        searchResponse = search("E0006", 0);
        assertThatThrownBy(() -> adapter("k", "k").search("서울", 10))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(PlaceErrorCode.ADDRESS_QUERY_TOO_BROAD));
    }

    @ParameterizedTest
    @ValueSource(strings = {"E0008", "E0012", "E0013"})
    @DisplayName("검색어 형식 때문에 거절되면 결과 없음")
    void rejectedKeyword(String code) {
        searchResponse = search(code, 0);
        assertThat(adapter("k", "k").search("12", 10)).isEqualTo(AddressSearchResult.empty());
    }

    @Test
    @DisplayName("승인키 오류 · 연결 실패 · 키 없음은 주소 검색을 쓸 수 없다는 오류")
    void unavailable() {
        searchResponse = search("E0001", 0);
        assertUnavailable(() -> adapter("k", "k").search("왕십리로 83", 10));

        searchResponse = "not json";
        assertUnavailable(() -> adapter("k", "k").search("왕십리로 83", 10));

        assertUnavailable(() -> adapter("", "k").search("왕십리로 83", 10));
        assertUnavailable(() -> adapter("k", "").locate(ADDRESS_ID));
        assertThat(requests).hasSize(2);
    }

    @Test
    @DisplayName("주소 id를 나눠 좌표제공 API를 부르고, 받은 UTM-K 좌표를 WGS84로 바꿔 돌려줌")
    void locate() {
        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"");

        Optional<GeoPoint> point = adapter("k", "coord-key").locate(ADDRESS_ID);

        assertThat(point).contains(new GeoPoint(37.5612, 127.0371));
        assertThat(converted.get(0)).containsExactly(958384.84, 1951310.21);
        assertThat(requests.get(0)).contains("confmKey=coord-key", "admCd=1120011500", "rnMgtSn=112003100001",
                "udrtYn=0", "buldMnnm=83", "buldSlno=21");
    }

    @Test
    @DisplayName("형식이 틀린 주소 id는 API를 부르지 않고, 좌표가 없거나 여러 곳이거나 한국 밖이면 빈 값")
    void locateNotFound() {
        assertThat(adapter("k", "k").locate("1120011500-112003100001-2-83-21")).isEmpty();
        assertThat(adapter("k", "k").locate("../addrLinkApi.do")).isEmpty();
        assertThat(requests).isEmpty();

        coordResponse = coord("");
        assertThat(adapter("k", "k").locate(ADDRESS_ID)).isEmpty();

        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"},{\"entX\":\"958500\",\"entY\":\"1951310.21\"");
        assertThat(adapter("k", "k").locate(ADDRESS_ID)).isEmpty();

        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"");
        convertResult = Optional.empty();
        assertThat(adapter("k", "k").locate(ADDRESS_ID)).isEmpty();
    }

    @Test
    @DisplayName("좌표 변환(PostGIS)에서 DB 오류가 나면 주소 검색을 쓸 수 없다는 오류")
    void convertFailure() {
        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"");
        convertFailure = new DataAccessResourceFailureException("connection refused");

        assertUnavailable(() -> adapter("k", "k").locate(ADDRESS_ID));
    }

    @Test
    @DisplayName("좌표 변환 DB 오류는 HTTP 503과 ADDRESS_SEARCH_UNAVAILABLE로 응답 (500 아님)")
    void convertFailureOverHttp() throws Exception {
        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"");
        convertFailure = new DataAccessResourceFailureException("connection refused");
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new AddressSearchController(new AddressSearchService(adapter("k", "k"))))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new JacksonJsonHttpMessageConverter(JsonMapper.builder().build()))
                .build();

        mockMvc.perform(get("/addresses/" + ADDRESS_ID + "/location"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ADDRESS_SEARCH_UNAVAILABLE"));
    }

    @Test
    @DisplayName("같은 승인키면 어댑터가 달라도 좌표제공 호출 간격을 함께 지킴")
    void sharesCoordSpacingByKey() {
        coordResponse = coord("\"entX\":\"958384.84\",\"entY\":\"1951310.21\"");
        CallSpacer spacer = new CallSpacer();
        Duration interval = Duration.ofMillis(300);

        // 간격은 앞 호출을 시작한 때부터 세므로, 첫 호출 전부터 잽니다.
        long start = System.nanoTime();
        adapter("k", "same-key", interval, spacer).locate(ADDRESS_ID);
        adapter("k", "same-key", interval, spacer).locate(ADDRESS_ID);
        assertThat((System.nanoTime() - start) / 1_000_000).isGreaterThanOrEqualTo(290);

        start = System.nanoTime();
        adapter("k", "other-key", interval, spacer).locate(ADDRESS_ID);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(250);
    }

    @Test
    @DisplayName("로그용 메시지에서 승인키(confmKey) 값을 가림")
    void masksKeys() {
        assertThat(JusoAddressAdapter.maskKeys("GET ...addrLinkApi.do?confmKey=SECRET&keyword=x: timeout"))
                .isEqualTo("GET ...addrLinkApi.do?confmKey=***&keyword=x: timeout");
        assertThat(JusoAddressAdapter.maskKeys(null)).isNull();
    }

    private void assertUnavailable(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(PlaceErrorCode.ADDRESS_SEARCH_UNAVAILABLE));
    }

    private JusoAddressAdapter adapter(String searchKey, String coordKey) {
        return adapter(searchKey, coordKey, Duration.ZERO, new CallSpacer());
    }

    private JusoAddressAdapter adapter(String searchKey, String coordKey, Duration coordInterval, CallSpacer spacer) {
        JusoAddressProperties properties = new JusoAddressProperties(searchKey, coordKey,
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), coordInterval);
        UtmkConverter converter = new UtmkConverter(null) {
            @Override
            Optional<GeoPoint> toWgs84(double x, double y) {
                converted.add(new double[] {x, y});
                if (convertFailure != null) {
                    throw convertFailure;
                }
                return convertResult;
            }
        };
        return new JusoAddressAdapter(properties, JsonMapper.builder().build(), converter, spacer);
    }

    private void respond(HttpExchange exchange, String body) throws IOException {
        requests.add(URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String search(String code, int total, String... jusos) {
        return """
                {"results":{"common":{"errorCode":"%s","errorMessage":"","totalCount":"%d","currentPage":"1","countPerPage":"10"},
                 "juso":[%s]}}
                """.formatted(code, total, String.join(",", jusos));
    }

    private static String juso(String roadAddr, String jibunAddr, String buildingName, String zipNo) {
        return """
                {"roadAddr":"%1$s (성수동1가)","roadAddrPart1":"%1$s","jibunAddr":"%2$s","bdNm":"%3$s","zipNo":"%4$s",
                 "admCd":"1120011500","rnMgtSn":"112003100001","udrtYn":"0","buldMnnm":"83","buldSlno":"21"}
                """.formatted(roadAddr, jibunAddr, buildingName, zipNo);
    }

    private static String coord(String fields) {
        String juso = fields.isEmpty() ? "" : "{" + fields + "}";
        return """
                {"results":{"common":{"errorCode":"0","errorMessage":"정상","totalCount":"1"},"juso":[%s]}}
                """.formatted(juso);
    }
}
