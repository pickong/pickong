package com.pickong.place.adapter.out.persistence.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.pickong.TestcontainersConfiguration;
import com.pickong.place.application.dto.PlaceSearchItem;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 링크 가져오기의 이름 · 주소 검색 SQL. 찾는 조건과 순서, 인덱스를 쓸 수 있는 식인지 실제 DB로 확인합니다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PlaceSearchQueryAdapterIntegrationTest {

    private static final String ADDRESS = "서울특별시 성동구 연무장길 12";

    /** 인덱스를 쓰기 전의 조건. 인덱스에 맞춘 SQL도 같은 장소를 같은 순서로 돌려줘야 합니다. */
    private static final String REFERENCE = """
            SELECT p.public_id
              FROM places p
             CROSS JOIN LATERAL (SELECT lower(regexp_replace(p.name, '\\s', '', 'g')) AS name_key) k
             WHERE p.visibility = 'PUBLIC' AND p.deleted_at IS NULL
               AND (strpos(k.name_key, ?) > 0 OR (char_length(k.name_key) >= 2 AND strpos(?, k.name_key) > 0))
             ORDER BY (k.name_key = ?) DESC, abs(char_length(k.name_key) - char_length(?)), p.id
             LIMIT ?
            """;

    @Autowired
    PlaceSearchQueryAdapter search;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        for (String name : List.of("스타벅스", "스타벅스 강남점", "스타 벅스 성수점", "스타", "벅스", "스", "치찌", "삼군김치찌개", "김칯", "각",
                "가나", "각나", "CU", "cu 성수점", "GS25", "GS25 성수점", "GS2", "25", "Blue Bottle 성수", "커피 100% 원두", "커피 1000 원두",
                "a_b", "axb 상점", "a\\b", "ab 상점", "(주)온유", "카페&바", "ＡＢ마트", "½컵", "☕커피", "베이비뵨(babybjorn co.,ltd)주", ".,", "((", "a&b", "본죽&비빔밥cafe", "7번가피자",
                "스타벅스", "가".repeat(37), "가".repeat(60))) {
            insert(name, ADDRESS, "PUBLIC", false);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"스타벅스", "스타벅스강남점", "스타벅스없는점", "스타", "벅스", "치찌", "김치찌개", "김치", "가나", "각나", "가", "각",
            "cu", "cu성수점", "gs25", "gs25성수점", "gs", "25", "2", "bluebottle", "bluebottle성수", "커피100%원두", "100%", "%", "%%", "_",
            "a_b", "__", "a\\b", "\\", "\\\\", "(주)온유", "온유", "카페&바", "&", "ＡＢ마트", "ab", "½컵", "1⁄2컵", "☕커피", "☕", "7번가피자대전점",
            "본죽&비빔밥cafe성수점", "뵨(babybjornco.,ltd)주", "co.,ltd", ".,", "((", "☕☕", "a&b", "n&b", "-a-", "없는이름", "ㅅㅌ", "ㅊㅉ", "'", "{스타,벅스}", "\"스타\"", ",", "null"})
    @DisplayName("인덱스를 쓰기 전과 같은 장소를 같은 순서로 돌려줌: 한글 · 영문 · 숫자 · 섞인 이름 · 특수문자")
    void sameAsReference(String key) {
        assertThat(byName(key)).isEqualTo(reference(key));
    }

    @Test
    @DisplayName("긴 이름: 부분 문자열로 찾는 최대 길이까지도, 넘어도 빠지는 장소가 없음")
    void longNames() {
        for (int length : new int[] {37, 49, 50, 51, 60, 200}) {
            assertThat(byName("가".repeat(length))).as("%d자", length).isEqualTo(reference("가".repeat(length))).isNotEmpty();
            String sentence = "스타벅스강남점" + "뷁".repeat(length - 7);
            assertThat(byName(sentence)).as("%d자 문장", length).isEqualTo(reference(sentence)).hasSize(5);
        }
        // 글자 수는 코드 포인트로 셉니다. 이모지는 하나가 char 두 개입니다.
        String emoji = "😀".repeat(PlaceSearchQueryAdapter.MAX_INDEXED_KEY_LENGTH - 4) + "스타벅스";
        assertThat(byName(emoji)).isEqualTo(reference(emoji)).isNotEmpty();
    }

    @Test
    @DisplayName("자모로만 겹치는 이름은 빼고, %와 _는 글자 그대로 찾음")
    void onlyRealMatches() {
        assertThat(names(search.findByNameKey("가나", 20))).containsExactly("가나");
        assertThat(names(search.findByNameKey("치찌", 20))).containsExactly("치찌", "삼군김치찌개");
        assertThat(names(search.findByNameKey("100%", 20))).containsExactly("커피 100% 원두");
        assertThat(names(search.findByNameKey("a_b", 20))).containsExactly("a_b");
        assertThat(names(search.findByNameKey("a\\b", 20))).containsExactly("a\\b");
    }

    @Test
    @DisplayName("이름 순서: 같은 이름(먼저 등록된 곳) → 길이가 가까운 순, limit까지만")
    void order() {
        assertThat(names(search.findByNameKey("스타벅스", 20)))
                .containsExactly("스타벅스", "스타벅스", "스타", "벅스", "스타벅스 강남점", "스타 벅스 성수점");
        assertThat(names(search.findByNameKey("스타벅스", 3))).containsExactly("스타벅스", "스타벅스", "스타");
    }

    @Test
    @DisplayName("비공개 · 삭제된 장소와 주소가 다른 장소는 찾지 않음")
    void onlyPublicPlaces() {
        String address = "서울특별시 성동구 연무장길 99";
        insert("성수제과", address, "PUBLIC", false);
        insert("성수제과", address, "PRIVATE", false);
        insert("성수제과", address, "PUBLIC", true);
        insert("성수제과", address + "-1", "PUBLIC", false);
        insert("온유제과", address, "PUBLIC", false);

        assertThat(search.findByNameKey("성수제과", 20)).hasSize(2);
        assertThat(search.findByNameKey("성수제과" + "뷁".repeat(60), 20)).hasSize(2);
        assertThat(names(search.findByAddress(address, 300))).containsExactly("성수제과", "온유제과");
        assertThat(search.findByAddress(address, 1)).hasSize(1);
    }

    @Test
    @DisplayName("두 SQL 모두 인덱스를 쓸 수 있음: 비교식이 인덱스 식과 달라지면 실패")
    void usesIndexes() {
        // 장소가 적으면 표 전체를 읽는 편이 싸서, 다른 방법이 있는지 보려고 끕니다.
        jdbc.execute("SET LOCAL enable_seqscan = off");
        String key = "스타벅스강남점";
        String byName = String.join("\n", jdbc.queryForList("EXPLAIN " + PlaceSearchQueryAdapter.BY_NAME, String.class,
                key, key, PlaceSearchQueryAdapter.substrings(key), key, key, 20));
        String byAddress = String.join("\n", jdbc.queryForList("EXPLAIN " + PlaceSearchQueryAdapter.BY_ADDRESS, String.class, ADDRESS, 300));

        assertThat(byName).contains("ix_places_name_jamo_trgm", "ix_places_name_compact_trgm").doesNotContain("Seq Scan");
        assertThat(byAddress).contains("ix_places_address_hash").doesNotContain("Seq Scan");
    }

    @Test
    @DisplayName("인덱스를 쓰지 않는 검색어: 50자 초과, 영문 · 숫자 두 글자, 부호가 이어진 이름")
    void whenToUseIndex() {
        assertThat(List.of("스타벅스", "치찌", "a가", "gs25", "a&b", "커피100%원두", "가".repeat(50)))
                .allMatch(PlaceSearchQueryAdapter::canUseIndex);
        assertThat(List.of("cu", "25", "a-", "((", "co.,ltd", "온유☕☕", "가".repeat(51)))
                .noneMatch(PlaceSearchQueryAdapter::canUseIndex);
    }

    @Test
    @DisplayName("부분 문자열: 2자 이상, 중복 없이")
    void substrings() {
        assertThat(PlaceSearchQueryAdapter.substrings("가나다")).containsExactlyInAnyOrder("가나", "가나다", "나다");
        assertThat(PlaceSearchQueryAdapter.substrings("가가가")).containsExactlyInAnyOrder("가가", "가가가");
        assertThat(PlaceSearchQueryAdapter.substrings("가")).isEmpty();
    }

    private List<String> byName(String key) {
        return search.findByNameKey(key, 20).stream().map(p -> p.publicId().toString()).toList();
    }

    private List<String> reference(String key) {
        return jdbc.queryForList(REFERENCE, UUID.class, key, key, key, key, 20).stream().map(UUID::toString).toList();
    }

    private static List<String> names(List<PlaceSearchItem> items) {
        return items.stream().map(PlaceSearchItem::name).toList();
    }

    private void insert(String name, String address, String visibility, boolean deleted) {
        jdbc.update("""
                INSERT INTO places (name, address, location, category, source_type, visibility, deleted_at)
                VALUES (?, ?, ST_SetSRID(ST_MakePoint(127.05, 37.54), 4326)::geography, 'CAFE', 'SYSTEM', ?,
                        CASE WHEN ? THEN now() END)
                """, name, address, visibility, deleted);
    }
}
