package com.pickong.placeimport.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.pickong.TestcontainersConfiguration;
import com.pickong.common.domain.GeoPoint;
import com.pickong.common.security.LoginUser;
import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.placeimport.application.dto.ExtractionOutcome;
import com.pickong.placeimport.application.dto.ExtractorInfo;
import com.pickong.placeimport.application.dto.FetchedContent;
import com.pickong.placeimport.application.port.in.ImportJobExecutionUseCase;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.port.out.AddressGeocodePort;
import com.pickong.placeimport.application.port.out.ExtractionRunPort;
import com.pickong.placeimport.application.port.out.ImportJobPersistencePort;
import com.pickong.placeimport.application.port.out.ImportStepException;
import com.pickong.placeimport.application.port.out.PlaceCandidateExtractorPort;
import com.pickong.placeimport.application.port.out.WebContentFetchPort;
import com.pickong.placeimport.application.service.ImportJobExecutionService;
import com.pickong.placeimport.application.service.PlaceImportProperties;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import com.pickong.placeimport.domain.vo.ImportFailure;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * 링크 가져오기 (#333): 실제 보안 필터 · 마이그레이션(V53) · 장소 검색 SQL · 실행 파이프라인을 함께 확인합니다.
 * 링크 수집과 LLM은 가짜를 넣어 실행 서비스를 직접 조립하고, 테스트마다 롤백합니다. 롤백하므로 커밋 뒤 비동기 실행은 일어나지 않고 실행은 직접 부릅니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class PlaceImportIntegrationTest {

    private static final String BLOG = "https://blog.naver.com/foodie_01/224500174059";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ImportJobPersistencePort jobs;

    @Autowired
    ExtractionRunPort runs;

    @Autowired
    PlaceSearchUseCase places;

    @Autowired
    PlaceImportProperties properties;

    @Autowired
    Clock clock;

    /** 다른 통합 테스트와 같은 Spring 컨텍스트를 쓰도록 빈을 바꾸지 않고, 실행 서비스만 가짜 수집 · LLM으로 조립합니다. */
    private final WebContentFetchPort fetcher = mock(WebContentFetchPort.class);
    private final PlaceCandidateExtractorPort extractor = mock(PlaceCandidateExtractorPort.class);
    private final AddressGeocodePort geocoder = mock(AddressGeocodePort.class);
    private ImportJobExecutionUseCase execution;

    private long me;
    private String onyuName;
    private UUID onyu;

    @BeforeEach
    void setUp() {
        execution = new ImportJobExecutionService(jobs, runs, fetcher, extractor, places, geocoder, properties, clock);
        me = insertUser();
        // 다른 테스트 데이터와 이름이 겹치지 않게 장소 이름에 무작위 꼬리를 붙입니다.
        onyuName = "카페 온유 " + suffix();
        onyu = insertPlace(onyuName, "서울특별시 성동구 연무장길 12", "성수동", "PUBLIC");
        when(extractor.info()).thenReturn(new ExtractorInfo("TEST", "test-model", "v1"));
        when(fetcher.fetch(any())).thenReturn(new FetchedContent("성수 나들이", "주말에 성수동 카페에 다녀왔어요. 아주 좋았어요.", BLOG));
    }

    @Test
    @DisplayName("링크: 201 RUNNING(0단계) → 실행 → DONE, 우리 DB 장소와 맞춘 후보 · 중복 · 확인 필요 · 실행 기록")
    void urlFlow() throws Exception {
        when(extractor.extract(anyString())).thenReturn(outcome(
                new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", "성수동", "카페 온유에 갔다"),
                new ExtractedCandidate("어디에도 없는 전망대 " + suffix(), null, null, "전망대"),
                new ExtractedCandidate(onyuName, null, null, "온유 또 언급")));

        String body = request(me, "{\"url\": \"https://m.blog.naver.com/foodie_01/224500174059?utm_source=x\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.step").value(0))
                .andExpect(jsonPath("$.totalSteps").value(4))
                .andExpect(jsonPath("$.source.type").value("URL"))
                .andExpect(jsonPath("$.source.value").value("https://m.blog.naver.com/foodie_01/224500174059?utm_source=x"))
                .andExpect(jsonPath("$.candidates", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        execution.run(Long.parseLong(id));

        job(me, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.step").value(4))
                .andExpect(jsonPath("$.failureReason").value(nullValue()))
                .andExpect(jsonPath("$.candidates", hasSize(3)))
                .andExpect(jsonPath("$.candidates[0].tempId").value("c1"))
                .andExpect(jsonPath("$.candidates[0].extractedAddress").value("서울 성동구 연무장길 12"))
                .andExpect(jsonPath("$.candidates[0].evidence").value("카페 온유에 갔다"))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.id").value(onyu.toString()))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.lat").value(37.5))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.isCustom").value(false))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.businessHours").value(nullValue()))
                .andExpect(jsonPath("$.candidates[0].needsReview").value(false))
                .andExpect(jsonPath("$.candidates[0].confidence").value(1.0))
                .andExpect(jsonPath("$.candidates[0].alreadySaved").value(false))
                .andExpect(jsonPath("$.candidates[1].matchedPlace").value(nullValue()))
                .andExpect(jsonPath("$.candidates[1].needsReview").value(true))
                .andExpect(jsonPath("$.candidates[1].alternatives", hasSize(0)))
                .andExpect(jsonPath("$.candidates[2].duplicateOf").value("c1"));

        assertThat(jdbc.queryForObject("SELECT normalized_url FROM import_jobs WHERE id = ?", String.class, Long.parseLong(id)))
                .isEqualTo(BLOG);
        assertThat(jdbc.queryForMap("""
                SELECT provider, model, prompt_version, status, candidate_count, input_tokens, output_tokens
                  FROM import_extraction_runs WHERE import_job_id = ?
                """, Long.parseLong(id)))
                .containsEntry("provider", "TEST")
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("candidate_count", 3)
                .containsEntry("input_tokens", 100);
    }

    @Test
    @DisplayName("이미 저장한 장소는 alreadySaved, 비공개 · 지운 장소는 맞추지 않음")
    void alreadySavedAndHiddenPlaces() throws Exception {
        jdbc.update("INSERT INTO saved_places (user_id, place_id, source_type) SELECT ?, id, 'SEARCH' FROM places WHERE public_id = ?",
                me, onyu);
        String hiddenName = "숨은 가게 " + suffix();
        insertPlace(hiddenName, "서울특별시 성동구 성수이로 1", "성수동", "PRIVATE");
        String deletedName = "지운 가게 " + suffix();
        UUID deleted = insertPlace(deletedName, "서울특별시 성동구 성수이로 2", "성수동", "PUBLIC");
        jdbc.update("UPDATE places SET deleted_at = now() WHERE public_id = ?", deleted);
        when(extractor.extract(anyString())).thenReturn(outcome(
                new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", "성수동", "온유"),
                new ExtractedCandidate(hiddenName, "서울 성동구 성수이로 1", "성수동", "숨은 가게"),
                new ExtractedCandidate(deletedName, "서울 성동구 성수이로 2", "성수동", "지운 가게")));

        String id = startAndRun(me, "{\"text\": \"성수동 카페 온유와 숨은 가게에 다녀왔어요\"}");

        job(me, id)
                .andExpect(jsonPath("$.source.type").value("TEXT"))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.id").value(onyu.toString()))
                .andExpect(jsonPath("$.candidates[0].alreadySaved").value(true))
                .andExpect(jsonPath("$.candidates[1].matchedPlace").value(nullValue()))
                .andExpect(jsonPath("$.candidates[1].alternatives", hasSize(0)))
                .andExpect(jsonPath("$.candidates[2].matchedPlace").value(nullValue()))
                .andExpect(jsonPath("$.candidates[2].alternatives", hasSize(0)));
        verify(fetcher, never()).fetch(any());
    }

    @Test
    @DisplayName("같은 링크(추적 파라미터만 다름)의 최근 결과는 다시 분석하지 않고 바로 DONE, 하루 요청 수에도 세지 않음")
    void cache() throws Exception {
        when(extractor.extract(anyString())).thenReturn(outcome(new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", null, null)));
        startAndRun(me, "{\"url\": \"" + BLOG + "\"}");
        long other = insertUser();

        request(other, "{\"url\": \"" + BLOG + "?fromRss=true\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.candidates[0].matchedPlace.id").value(onyu.toString()));

        verify(extractor, times(1)).extract(anyString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_jobs WHERE user_id = ? AND cache_hit", Integer.class, other))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("같은 회원이 같은 링크를 다시 보내면 최근에 끝낸 작업을 그대로 돌려주고 새 작업을 만들지 않음")
    void sameUserSameLinkReturnsExistingJob() throws Exception {
        when(extractor.extract(anyString())).thenReturn(outcome(new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", null, null)));
        String first = startAndRun(me, "{\"url\": \"" + BLOG + "\"}");

        for (int i = 0; i < 3; i++) {
            request(me, "{\"url\": \"" + BLOG + "?fromRss=true\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(first))
                    .andExpect(jsonPath("$.status").value("DONE"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_jobs WHERE user_id = ?", Integer.class, me)).isEqualTo(1);
    }

    @Test
    @DisplayName("저장된 후보의 장소가 그 뒤 지워지거나 공개가 끝나면 읽을 때 빼고, 확인된 장소였으면 확인 필요로 바뀜")
    void storedCandidatesFollowCurrentPlaces() throws Exception {
        when(extractor.extract(anyString())).thenReturn(outcome(new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", "성수동", "온유")));
        String id = startAndRun(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}");
        job(me, id).andExpect(jsonPath("$.candidates[0].matchedPlace.id").value(onyu.toString()));

        jdbc.update("UPDATE places SET deleted_at = now() WHERE public_id = ?", onyu);

        job(me, id)
                .andExpect(jsonPath("$.candidates[0].matchedPlace").value(nullValue()))
                .andExpect(jsonPath("$.candidates[0].needsReview").value(true))
                .andExpect(jsonPath("$.candidates[0].alternatives[*].id", not(hasItem(onyu.toString()))));
    }

    @Test
    @DisplayName("그만두기: 204, 상태 CANCELED, 그 뒤 실행해도 아무것도 하지 않음. 이미 끝난 작업은 그대로")
    void cancel() throws Exception {
        String id = JsonPath.read(request(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(delete("/api/v1/place-imports/" + id).servletPath("/api/v1")
                        .with(authentication(member(me))).with(csrf()))
                .andExpect(status().isNoContent());
        execution.run(Long.parseLong(id));

        job(me, id).andExpect(jsonPath("$.status").value("CANCELED"));
        verify(extractor, never()).extract(anyString());
    }

    @Test
    @DisplayName("수집 실패는 FAILED + 실패 사유 문장, 다시 해도 같은 실패는 재시도하지 않음")
    void fetchFailure() throws Exception {
        when(fetcher.fetch(any())).thenThrow(new ImportStepException(ImportFailure.SOURCE_NOT_FOUND));

        String id = startAndRun(me, "{\"url\": \"https://example.com/private\"}");

        job(me, id)
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.step").value(1))
                .andExpect(jsonPath("$.failureCode").value("SOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.failureReason").value(ImportFailure.SOURCE_NOT_FOUND.message()));
        verify(fetcher, times(1)).fetch(any());
    }

    @Test
    @DisplayName("LLM 일시 실패는 한 번 재시도하고, 시도마다 실행 기록을 남김")
    void extractionRetry() throws Exception {
        when(extractor.extract(anyString()))
                .thenThrow(new ImportStepException(ImportFailure.EXTRACTION_FAILED))
                .thenReturn(outcome(new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", null, null)));

        String id = startAndRun(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}");

        job(me, id).andExpect(jsonPath("$.status").value("DONE"));
        assertThat(jdbc.queryForList("SELECT status FROM import_extraction_runs WHERE import_job_id = ? ORDER BY id",
                String.class, Long.parseLong(id))).containsExactly("FAILED", "SUCCEEDED");
    }

    @Test
    @DisplayName("LLM 서버가 붐비면 3번 더 기다렸다가 시도하고, 그래도 붐비면 EXTRACTION_BUSY + 붐빔 문구")
    void extractionBusy() throws Exception {
        ImportStepException busy = new ImportStepException(ImportFailure.EXTRACTION_BUSY);
        when(extractor.extract(anyString()))
                .thenThrow(busy, busy, busy)
                .thenReturn(outcome(new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", null, null)));
        String recovered = startAndRun(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}");
        job(me, recovered).andExpect(jsonPath("$.status").value("DONE"));
        verify(extractor, times(4)).extract(anyString());

        when(extractor.extract(anyString())).thenThrow(busy);
        String failed = startAndRun(me, "{\"text\": \"망원동 국수집에 다녀왔어요 맛있었어요\"}");
        job(me, failed)
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureCode").value("EXTRACTION_BUSY"))
                .andExpect(jsonPath("$.failureReason").value(ImportFailure.EXTRACTION_BUSY.message()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_extraction_runs WHERE import_job_id = ?",
                Integer.class, Long.parseLong(failed))).isEqualTo(4);
    }

    @Test
    @DisplayName("우리 DB에 없고 주소가 있는 후보만 주소를 좌표로 바꿈: 찾은 장소 · 동네만 있는 후보 · 중복 · 못 찾은 주소는 좌표 없음")
    void geocodesOnlyUnmatchedWithAddress() throws Exception {
        String unknown = "멕시타이거 " + suffix();
        String unknown2 = "모아 강남 " + suffix();
        when(extractor.extract(anyString())).thenReturn(outcome(
                new ExtractedCandidate(onyuName, "서울 성동구 연무장길 12", null, null),
                new ExtractedCandidate(unknown, "서울특별시 강남구 테헤란로1길 42 B1층 1호", null, "멕시타이거"),
                new ExtractedCandidate("어딘가 국수집 " + suffix(), null, "망원동", null),
                new ExtractedCandidate(unknown, "서울특별시 강남구 테헤란로1길 42", null, null),
                new ExtractedCandidate(unknown2, "서울특별시 강남구 테헤란로5길 31", null, null)));
        when(geocoder.geocode("서울특별시 강남구 테헤란로1길 42 B1층 1호"))
                .thenReturn(GeocodeResult.found(new GeoPoint(37.4985, 127.0281), "서울특별시 강남구 테헤란로1길 42"));
        when(geocoder.geocode("서울특별시 강남구 테헤란로5길 31")).thenReturn(GeocodeResult.of(GeocodeResult.Status.AMBIGUOUS));

        String id = startAndRun(me, "{\"text\": \"강남역 맛집 멕시타이거와 모아 강남에 다녀왔어요\"}");

        job(me, id)
                .andExpect(jsonPath("$.candidates[0].matchedPlace.id").value(onyu.toString()))
                .andExpect(jsonPath("$.candidates[0].geocodedLocation").value(nullValue()))
                .andExpect(jsonPath("$.candidates[1].matchedPlace").value(nullValue()))
                .andExpect(jsonPath("$.candidates[1].geocodedLocation.lat").value(37.4985))
                .andExpect(jsonPath("$.candidates[1].geocodedLocation.lng").value(127.0281))
                .andExpect(jsonPath("$.candidates[1].geocodedLocation.roadAddress").value("서울특별시 강남구 테헤란로1길 42"))
                .andExpect(jsonPath("$.candidates[2].geocodedLocation").value(nullValue()))
                .andExpect(jsonPath("$.candidates[3].duplicateOf").value("c2"))
                .andExpect(jsonPath("$.candidates[3].geocodedLocation").value(nullValue()))
                .andExpect(jsonPath("$.candidates[4].geocodedLocation").value(nullValue()));
        verify(geocoder, times(2)).geocode(anyString());
    }

    @Test
    @DisplayName("좌표 변환이 예외를 던져도 작업은 DONE, 그 후보만 좌표 없음")
    void geocodeFailureKeepsJob() throws Exception {
        when(extractor.extract(anyString())).thenReturn(outcome(
                new ExtractedCandidate("멕시타이거 " + suffix(), "서울특별시 강남구 테헤란로1길 42", null, null)));
        when(geocoder.geocode(anyString())).thenThrow(new IllegalStateException("boom"));

        String id = startAndRun(me, "{\"text\": \"강남역 맛집 멕시타이거에 다녀왔어요\"}");

        job(me, id)
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.candidates[0].geocodedLocation").value(nullValue()));
    }

    @Test
    @DisplayName("본문이 거의 없으면 LLM을 부르지 않고 CONTENT_EMPTY")
    void emptyContent() throws Exception {
        when(fetcher.fetch(any())).thenReturn(new FetchedContent(null, "로그인", BLOG));

        String id = startAndRun(me, "{\"url\": \"" + BLOG + "\"}");

        job(me, id).andExpect(jsonPath("$.failureCode").value("CONTENT_EMPTY"));
        verify(extractor, never()).extract(anyString());
    }

    @Test
    @DisplayName("입력 오류 400: 둘 다 없음 · 둘 다 있음 · 링크 형식 · 텍스트 길이")
    void invalidInput() throws Exception {
        request(me, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_SOURCE_REQUIRED"));
        request(me, "{\"url\": \"https://a.com\", \"text\": \"본문\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_SOURCE_CONFLICT"));
        request(me, "{\"url\": \"blog.naver.com/a/1\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IMPORT_URL"));
        request(me, "{\"text\": \"" + "가".repeat(20_001) + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IMPORT_TEXT_TOO_LONG"));
    }

    @Test
    @DisplayName("진행 중인 작업이 2개면 429, 하루 30번을 넘으면 429")
    void limits() throws Exception {
        request(me, "{\"text\": \"첫 번째 본문입니다\"}").andExpect(status().isCreated());
        request(me, "{\"text\": \"두 번째 본문입니다\"}").andExpect(status().isCreated());
        request(me, "{\"text\": \"세 번째 본문입니다\"}").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("IMPORT_ALREADY_RUNNING"));

        long busy = insertUser();
        jdbc.update("""
                INSERT INTO import_jobs (user_id, source_type, source_value, status, step, failure_code)
                SELECT ?, 'TEXT', '본문', 'FAILED', 1, 'UNKNOWN' FROM generate_series(1, 30)
                """, busy);
        request(busy, "{\"text\": \"서른한 번째 본문\"}").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("IMPORT_DAILY_LIMIT"));
    }

    @Test
    @DisplayName("남의 작업 · 없는 작업 · 숫자가 아닌 id는 404, 로그인 없이 401")
    void accessControl() throws Exception {
        String id = JsonPath.read(request(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        long other = insertUser();

        job(other, id).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("IMPORT_JOB_NOT_FOUND"));
        job(me, "999999999").andExpect(status().isNotFound());
        job(me, "abc").andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/place-imports/" + id).servletPath("/api/v1")
                        .with(authentication(member(other))).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/place-imports/" + id).servletPath("/api/v1")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("오래 멈춘 진행 중 작업은 TIMEOUT 실패로 정리")
    void staleJobs() throws Exception {
        String id = JsonPath.read(request(me, "{\"text\": \"성수동 카페 온유에 다녀왔어요\"}")
                .andReturn().getResponse().getContentAsString(), "$.id");
        jdbc.update("UPDATE import_jobs SET updated_at = now() - interval '10 minutes' WHERE id = ?", Long.parseLong(id));

        assertThat(execution.failStaleJobs()).isGreaterThanOrEqualTo(1);

        job(me, id).andExpect(jsonPath("$.status").value("FAILED")).andExpect(jsonPath("$.failureCode").value("TIMEOUT"));
    }

    // ---- 요청 ----

    private String startAndRun(long userId, String json) throws Exception {
        String id = JsonPath.read(request(userId, json).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        execution.run(Long.parseLong(id));
        return id;
    }

    private ResultActions request(long userId, String json) throws Exception {
        return mvc.perform(post("/api/v1/place-imports").servletPath("/api/v1")
                .with(authentication(member(userId))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions job(long userId, String id) throws Exception {
        return mvc.perform(get("/api/v1/place-imports/" + id).servletPath("/api/v1")
                .with(authentication(member(userId))));
    }

    // ---- 데이터 ----

    private static ExtractionOutcome outcome(ExtractedCandidate... candidates) {
        return new ExtractionOutcome(List.of(candidates), 100, 20, BigDecimal.ZERO, "{\"places\": []}");
    }

    private long insertUser() {
        String username = "i" + suffix();
        long id = jdbc.queryForObject("INSERT INTO users (username, email) VALUES (?, ?) RETURNING id",
                Long.class, username, username + "@example.com");
        jdbc.update("""
                INSERT INTO user_terms_agreements (user_id, terms_id, agreed_at)
                SELECT ?, id, now() FROM terms WHERE is_required = TRUE
                """, id);
        return id;
    }

    /** 공개 장소는 SYSTEM, 비공개 장소는 내가 만든 장소(CUSTOM) */
    private UUID insertPlace(String name, String address, String region, String visibility) {
        boolean isPublic = "PUBLIC".equals(visibility);
        return jdbc.queryForObject("""
                INSERT INTO places (source_type, name, address, region, location, category, visibility, owner_id)
                VALUES (?, ?, ?, ?, ST_SetSRID(ST_MakePoint(127.0, 37.5), 4326)::geography, 'CAFE', ?, ?)
                RETURNING public_id
                """, UUID.class, isPublic ? "SYSTEM" : "CUSTOM", name, address, region, visibility, isPublic ? null : me);
    }

    private static String suffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private static UsernamePasswordAuthenticationToken member(long userId) {
        return UsernamePasswordAuthenticationToken.authenticated(
                new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }
}
