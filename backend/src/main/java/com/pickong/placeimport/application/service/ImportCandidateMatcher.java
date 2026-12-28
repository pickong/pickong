package com.pickong.placeimport.application.service;

import com.pickong.place.application.dto.PlaceSearchItem;
import com.pickong.place.application.port.in.PlaceSearchUseCase;
import com.pickong.placeimport.application.dto.GeocodeResult;
import com.pickong.placeimport.application.dto.GeocodedLocation;
import com.pickong.placeimport.application.dto.ImportCandidate;
import com.pickong.placeimport.application.dto.ImportPlace;
import com.pickong.placeimport.application.port.out.AddressGeocodePort;
import com.pickong.placeimport.domain.policy.BuildingAddress;
import com.pickong.placeimport.domain.policy.CandidateDeduplicationPolicy;
import com.pickong.placeimport.domain.policy.CandidateMatchPolicy;
import com.pickong.placeimport.domain.vo.ExtractedCandidate;
import com.pickong.placeimport.domain.vo.MatchResult;
import com.pickong.placeimport.domain.vo.PlaceOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 추출한 후보를 우리 DB의 공개 장소와 맞춥니다(MATCH 단계). 후보마다 place 모듈에서 <b>같은 건물의
 * 장소 전부</b>와 이름이 비슷한 장소를 찾습니다. 지점이 많은 브랜드는 이름 검색 20곳 안에 정답이 없을 때가 많기 때문입니다.
 * 확인됨 · 확인 필요 · 일치도는 {@link CandidateMatchPolicy}, 같은 장소 중복은 {@link CandidateDeduplicationPolicy}가 정합니다.
 * <p>우리 DB에서 확인되지 않았고 주소가 있는 후보만 주소를 좌표로 바꿉니다({@link AddressGeocodePort}). 이미 있는 장소는
 * 그 장소와 좌표를 그대로 쓰므로 바꾸지 않고, 중복 후보도 처음 나온 후보만 바꿉니다. 바꾸지 못해도 후보는 그대로 둡니다.
 * <p>지번주소처럼 건물을 바로 찾을 수 없던 후보는, 좌표를 찾으면서 함께 받은 도로명주소로 한 번 더 맞춰 봅니다(추가 호출 없음).
 */
class ImportCandidateMatcher {

    private static final Logger log = LoggerFactory.getLogger(ImportCandidateMatcher.class);

    /** 후보 하나에 맞춰 볼 장소 수 */
    static final int SEARCH_LIMIT = 20;

    /** 건물 하나의 장소를 모두 가져올 수 있는 수 (적재한 상가에서 가장 많은 건물이 269곳) */
    static final int BUILDING_LIMIT = 300;

    /** 작업 하나에서 좌표로 바꿀 최대 후보 수 (좌표 API 호출 한도를 지키고 작업이 너무 길어지지 않게) */
    static final int MAX_GEOCODES = 15;

    /** 작업 하나의 좌표 변환 전체 시간 예산. 넘으면 남은 후보는 좌표 없이 둡니다(작업이 오래 멈춘 작업 정리 시간에 걸리지 않게). */
    static final Duration GEOCODE_BUDGET = Duration.ofSeconds(30);

    /** 좌표 변환이 이만큼 연속으로 실패(API 오류 · 시간 초과)하면 API가 안 되는 것으로 보고 남은 후보는 건너뜁니다. */
    static final int MAX_CONSECUTIVE_FAILURES = 3;

    private final PlaceSearchUseCase places;
    private final AddressGeocodePort geocoder;
    private final Duration geocodeBudget;
    private final LongSupplier nanoTime;

    ImportCandidateMatcher(PlaceSearchUseCase places, AddressGeocodePort geocoder) {
        this(places, geocoder, GEOCODE_BUDGET, System::nanoTime);
    }

    ImportCandidateMatcher(PlaceSearchUseCase places, AddressGeocodePort geocoder, Duration geocodeBudget, LongSupplier nanoTime) {
        this.places = places;
        this.geocoder = geocoder;
        this.geocodeBudget = geocodeBudget;
        this.nanoTime = nanoTime;
    }

    List<ImportCandidate> match(List<ExtractedCandidate> extracted) {
        List<Matched> matched = new ArrayList<>(extracted.size());
        for (int i = 0; i < extracted.size(); i++) {
            ExtractedCandidate candidate = extracted.get(i);
            matched.add(matchAt("c" + (i + 1), candidate, candidate.address(),
                    places.searchByName(candidate.name(), SEARCH_LIMIT)));
        }
        List<String> duplicates = duplicateOf(matched);
        List<GeocodedLocation> locations = geocodeUnmatched(matched, duplicates);
        // 도로명주소로 다시 맞춰 확인된 후보가 다른 후보와 같은 장소일 수 있어 다시 봅니다.
        duplicates = duplicateOf(matched);

        List<ImportCandidate> result = new ArrayList<>(matched.size());
        for (int i = 0; i < matched.size(); i++) {
            Matched m = matched.get(i);
            MatchResult r = m.result();
            result.add(new ImportCandidate(
                    m.tempId(),
                    m.candidate().name(),
                    m.candidate().address() != null ? m.candidate().address() : m.candidate().region(),
                    m.candidate().evidence(),
                    r.matchedId() == null ? null : m.places().get(r.matchedId()),
                    r.alternativeIds().stream().map(m.places()::get).toList(),
                    r.confidence(),
                    r.needsReview(),
                    duplicates.get(i),
                    r.needsReview() ? locations.get(i) : null));
        }
        return result;
    }

    /** @param address 건물을 찾을 주소. 후보의 주소이거나, 그 주소로 찾은 도로명주소 */
    private Matched matchAt(String tempId, ExtractedCandidate candidate, String address, List<PlaceSearchItem> byName) {
        String building = BuildingAddress.parse(address).flatMap(BuildingAddress::fullText).orElse(null);
        List<PlaceSearchItem> inBuilding = building == null ? List.of() : places.searchByRoadAddress(building, BUILDING_LIMIT);
        Map<String, ImportPlace> found = new LinkedHashMap<>();
        Stream.concat(inBuilding.stream(), byName.stream())
                .forEach(item -> found.putIfAbsent(item.publicId().toString(), ImportPlace.from(item)));
        MatchResult result = CandidateMatchPolicy.match(
                new ExtractedCandidate(candidate.name(), address, candidate.region(), candidate.evidence()),
                options(inBuilding), options(byName));
        return new Matched(tempId, candidate, building, byName, result, found);
    }

    private static List<PlaceOption> options(List<PlaceSearchItem> items) {
        return items.stream().map(p -> new PlaceOption(p.publicId().toString(), p.name(), p.address(), p.region())).toList();
    }

    private static List<String> duplicateOf(List<Matched> matched) {
        return CandidateDeduplicationPolicy.duplicateOf(matched.stream()
                .map(m -> new CandidateDeduplicationPolicy.Item(m.tempId(), m.result().matchedId(), m.candidate()))
                .toList());
    }

    /** 확인되지 않은 후보의 주소를 좌표로 바꿉니다. 함께 받은 도로명주소로 건물을 새로 알게 되면 matched를 바꿔 넣습니다. */
    private List<GeocodedLocation> geocodeUnmatched(List<Matched> matched, List<String> duplicates) {
        List<GeocodedLocation> locations = new ArrayList<>(matched.size());
        int geocoded = 0;
        int consecutiveFailures = 0;
        long deadline = nanoTime.getAsLong() + geocodeBudget.toNanos();
        for (int i = 0; i < matched.size(); i++) {
            Matched m = matched.get(i);
            GeocodedLocation location = null;
            boolean wanted = m.result().needsReview() && duplicates.get(i) == null && m.candidate().address() != null;
            boolean canCall = geocoded < MAX_GEOCODES && consecutiveFailures < MAX_CONSECUTIVE_FAILURES
                    && nanoTime.getAsLong() < deadline;
            if (wanted && canCall) {
                geocoded++;
                Geocoded g = geocode(m.candidate().address());
                location = g.location();
                consecutiveFailures = g.failed() ? consecutiveFailures + 1 : 0;
                if (m.building() == null && g.sameAddress()) {
                    matched.set(i, matchAt(m.tempId(), m.candidate(), location.roadAddress(), m.byName()));
                }
            }
            locations.add(location);
        }
        return locations;
    }

    /** failed: API가 안 됨(예외 · UNAVAILABLE). 못 찾음 · 여러 곳은 실패로 세지 않습니다. */
    private Geocoded geocode(String address) {
        GeocodeResult result;
        try {
            result = geocoder.geocode(address);
        } catch (RuntimeException e) {
            // 좌표는 덤이라 실패해도 후보는 그대로 두고 사용자가 지도에서 직접 지정합니다.
            // 예외 메시지에 외부 API 요청 주소(키 포함)가 들어갈 수 있어 종류만 남깁니다.
            log.warn("주소 좌표 변환 실패: {}", e.getClass().getSimpleName());
            return new Geocoded(null, true, false);
        }
        if (result == null || result.status() == GeocodeResult.Status.UNAVAILABLE) {
            return new Geocoded(null, true, false);
        }
        return result.status() == GeocodeResult.Status.FOUND
                ? new Geocoded(new GeocodedLocation(result.point().latitude(), result.point().longitude(), result.roadAddress()), false,
                        result.sameAddress())
                : new Geocoded(null, false, false);
    }

    private record Geocoded(GeocodedLocation location, boolean failed, boolean sameAddress) {
    }

    /**
     * @param building 장소를 모두 찾아본 건물의 도로명주소. 주소가 불완전해 찾지 못했으면 null
     * @param byName   이름으로 찾은 장소
     * @param places   찾은 장소 전부 (공개 id → 장소)
     */
    private record Matched(String tempId, ExtractedCandidate candidate, String building, List<PlaceSearchItem> byName,
                           MatchResult result, Map<String, ImportPlace> places) {
    }
}
