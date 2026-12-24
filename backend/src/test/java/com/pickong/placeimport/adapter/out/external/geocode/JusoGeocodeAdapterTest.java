package com.pickong.placeimport.adapter.out.external.geocode;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.common.domain.GeoPoint;
import com.pickong.common.throttle.CallSpacer;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.dto.GeocodeResult.Status;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * 행정안전부 API 응답을 흉내 내는 로컬 HTTP 서버로 검색 → 건물 고르기 → 좌표 → 변환 흐름을 확인합니다. 실제 API는 부르지 않습니다.
 * 좌표계 변환(PostGIS)은 PostgisUtmkConverterTest에서 따로 확인하고, 여기서는 받은 UTM-K 좌표를 그대로 넘기는지만 봅니다.
 */
class JusoGeocodeAdapterTest {

    private HttpServer server;
    private String searchResponse;
    private String coordResponse;
    private final List<String> requests = new ArrayList<>();
    private final List<double[]> converted = new ArrayList<>();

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
    @DisplayName("층 · 호수를 뺀 주소로 검색하고, 한 건물이면 그 건물 코드로 좌표를 받아 변환")
    void found() {
        searchResponse = search(1, juso("서울특별시 강남구 테헤란로1길 42", "강남구", "테헤란로1길", "0", "42", "0"));
        coordResponse = coord("958384.84", "1944091.37");

        GeocodeResult result = adapter("search-key", "coord-key").geocode("서울특별시 강남구 테헤란로1길 42 B1층 1호");

        assertThat(result.status()).isEqualTo(Status.FOUND);
        assertThat(result.point()).isEqualTo(new GeoPoint(37.5, 127.0));
        assertThat(result.roadAddress()).isEqualTo("서울특별시 강남구 테헤란로1길 42");
        assertThat(converted).hasSize(1);
        assertThat(converted.get(0)).containsExactly(958384.84, 1944091.37);
        assertThat(requests.get(0)).contains("keyword=서울특별시 강남구 테헤란로1길 42&").contains("confmKey=search-key");
        assertThat(requests.get(1)).contains("confmKey=coord-key", "admCd=1168010100", "rnMgtSn=116804166040",
                "udrtYn=0", "buldMnnm=42", "buldSlno=0");
    }

    @Test
    @DisplayName("결과가 여러 개면 도로명 · 번호가 같은 하나만 고르고, 같은 게 둘 이상이면 고르지 않음 (첫 번째를 임의로 고르지 않음)")
    void severalResults() {
        searchResponse = search(2,
                juso("서울특별시 강남구 테헤란로1길 42", "강남구", "테헤란로1길", "0", "42", "0"),
                juso("서울특별시 강남구 테헤란로1길 42-1", "강남구", "테헤란로1길", "0", "42", "1"));
        coordResponse = coord("958384.84", "1944091.37");
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42-1").status()).isEqualTo(Status.FOUND);
        assertThat(requests.get(1)).contains("buldSlno=1");

        searchResponse = search(2,
                juso("서울특별시 강남구 테헤란로1길 42", "강남구", "테헤란로1길", "0", "42", "0"),
                juso("경기도 수원시 영통구 테헤란로1길 42", "수원시 영통구", "테헤란로1길", "0", "42", "0"));
        assertThat(adapter("k", "k").geocode("테헤란로1길 42").status()).isEqualTo(Status.AMBIGUOUS);
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.FOUND);
    }

    @Test
    @DisplayName("한 페이지보다 많이 걸리면 고르지 않고, 다른 건물만 걸리면 찾지 못함")
    void tooManyOrDifferent() {
        searchResponse = search(25, juso("서울특별시 강남구 테헤란로1길 42", "강남구", "테헤란로1길", "0", "42", "0"));
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.AMBIGUOUS);

        searchResponse = search(1, juso("서울특별시 강남구 테헤란로1길 44", "강남구", "테헤란로1길", "0", "44", "0"));
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.NOT_FOUND);
        assertThat(converted).isEmpty();
    }

    @Test
    @DisplayName("키가 없거나 번호 없는 주소면 부르지 않고, API 오류 · 좌표 없음은 좌표 없이 돌려줌")
    void failures() {
        assertThat(adapter("", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.UNAVAILABLE);
        assertThat(adapter("k", "k").geocode("강남역 근처").status()).isEqualTo(Status.NOT_FOUND);
        assertThat(requests).isEmpty();

        searchResponse = """
                {"results":{"common":{"errorCode":"E0001","errorMessage":"승인되지 않은 KEY 입니다.","totalCount":"0"},"juso":null}}
                """;
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.UNAVAILABLE);

        searchResponse = search(1, juso("서울특별시 강남구 테헤란로1길 42", "강남구", "테헤란로1길", "0", "42", "0"));
        coordResponse = """
                {"results":{"common":{"errorCode":"0","errorMessage":"정상","totalCount":"0"},"juso":[]}}
                """;
        assertThat(adapter("k", "k").geocode("서울 강남구 테헤란로1길 42").status()).isEqualTo(Status.NOT_FOUND);
    }

    @Test
    @DisplayName("지번주소: 결과의 지번이 물어본 지번과 같을 때만 같은 주소로 표시하고, 다르면 좌표만 돌려줌")
    void lotAddress() {
        searchResponse = search(1, juso("서울특별시 성동구 연무장길 12", "성동구", "연무장길", "0", "12", "0")
                .replace("\"bdNm\"", "\"jibunAddr\":\"서울특별시 성동구 성수동2가 300-1 온유빌딩\",\"bdNm\""));
        coordResponse = coord("958384.84", "1944091.37");

        assertThat(adapter("k", "k").geocode("서울 성동구 성수동2가 300-1").sameAddress()).isTrue();

        GeocodeResult other = adapter("k", "k").geocode("서울 성동구 성수동2가 300-12");
        assertThat(other.status()).isEqualTo(Status.FOUND);
        assertThat(other.sameAddress()).isFalse();
    }

    // ---- 도우미 ----

    private JusoGeocodeAdapter adapter(String searchKey, String coordKey) {
        JusoProperties properties = new JusoProperties(searchKey, coordKey,
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(3), Duration.ZERO);
        PostgisUtmkConverter converter = new PostgisUtmkConverter(null) {
            @Override
            Optional<GeoPoint> toWgs84(double x, double y) {
                converted.add(new double[] {x, y});
                return Optional.of(new GeoPoint(37.5, 127.0));
            }
        };
        return new JusoGeocodeAdapter(properties, JsonMapper.builder().build(), converter, new CallSpacer());
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        requests.add(URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String search(int total, String... jusos) {
        return """
                {"results":{"common":{"errorCode":"0","errorMessage":"정상","totalCount":"%d","currentPage":"1","countPerPage":"10"},
                 "juso":[%s]}}
                """.formatted(total, String.join(",", jusos));
    }

    private static String juso(String roadAddr, String sggNm, String rn, String udrtYn, String mainNo, String subNo) {
        return """
                {"roadAddr":"%1$s","roadAddrPart1":"%1$s","sggNm":"%2$s","rn":"%3$s","udrtYn":"%4$s","buldMnnm":"%5$s",
                 "buldSlno":"%6$s","admCd":"1168010100","rnMgtSn":"116804166040","bdNm":""}
                """.formatted(roadAddr, sggNm, rn, udrtYn, mainNo, subNo);
    }

    private static String coord(String x, String y) {
        return """
                {"results":{"common":{"errorCode":"0","errorMessage":"정상","totalCount":"1"},
                 "juso":[{"admCd":"1168010100","rnMgtSn":"116804166040","udrtYn":"0","buldMnnm":"42","buldSlno":"0",
                          "entX":"%s","entY":"%s","bdNm":""}]}}
                """.formatted(x, y);
    }

    @Test
    @DisplayName("로그용 메시지에서 승인키(confmKey) 값을 가림")
    void masksKeysInLogMessage() {
        String message = "I/O error on GET request for \"https://business.juso.go.kr/addrlink/addrLinkApi.do?confmKey=SECRET123&keyword=x\": timeout";
        assertThat(JusoGeocodeAdapter.maskKeys(message))
                .doesNotContain("SECRET123")
                .contains("confmKey=***&keyword=x");
        assertThat(JusoGeocodeAdapter.maskKeys("...addrCoordApi.do?confmKey=COORD\": x")).isEqualTo("...addrCoordApi.do?confmKey=***\": x");
        assertThat(JusoGeocodeAdapter.maskKeys(null)).isNull();
    }
}
