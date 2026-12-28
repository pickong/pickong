package com.pickong.placeimport.application.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 장소 매칭 측정용 DB. 운영과 같은 이미지(postgis 16-3.5)의 임시 컨테이너에 Flyway를 적용하고, 운영과 같은
 * {@code scripts/store-places/load.sh}로 저장소의 상가 CSV를 넣습니다. 로컬 개발 DB · 운영 DB는 쓰지 않습니다.
 * <p>실행 계획과 쿼리 통계를 SQL 복사 없이 얻으려고 auto_explain · pg_stat_statements를 켠 것만 운영과 다릅니다.
 */
final class MatchEvalDatabase {

    static final String ENABLED = "MATCH_EVAL";

    private static final Path ROOT = Path.of("..");

    private MatchEvalDatabase() {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        @ServiceConnection
        PostgreSQLContainer matchEvalPostgres() {
            PostgreSQLContainer container = new PostgreSQLContainer(
                    DockerImageName.parse("postgis/postgis:16-3.5").asCompatibleSubstituteFor("postgres"));
            container.setCommand("postgres", "-c", "fsync=off",
                    "-c", "shared_preload_libraries=pg_stat_statements,auto_explain");
            return container;
        }
    }

    /**
     * 평가에 쓰는 상가 한 곳. id · 이름 · 주소는 DB에 들어간 값이고, 지번 · 법정동은 DB에 없어 CSV에서 읽습니다.
     *
     * @param bizId 상가업소번호. 실행할 때마다 바뀌는 public_id 대신 정답을 가리키는 값
     */
    record Store(long id, String publicId, String bizId, String storeName, String name, String address, String region,
                 String lotAddress, String legalDong) {

        /** 이름(공백 · 대소문자 무시)과 주소가 같으면 같은 가게가 두 번 들어온 것으로 보고 어느 쪽이든 정답으로 칩니다. */
        String identity() {
            return PlaceNames.compact(name) + "|" + address;
        }
    }

    static List<Path> csvFiles() throws IOException {
        try (Stream<Path> files = Files.list(ROOT)) {
            return files.filter(f -> f.toString().endsWith(".csv")).sorted().toList();
        }
    }

    /** 이미 넣었으면 건너뜁니다(같은 컨테이너를 두 테스트가 함께 쓰는 경우). */
    static void load(PostgreSQLContainer container, JdbcTemplate jdbc) throws IOException, InterruptedException {
        if (jdbc.queryForObject("SELECT count(*) FROM place_external_refs", Long.class) > 0) {
            return;
        }
        ProcessBuilder script = new ProcessBuilder("bash", "scripts/store-places/load.sh").inheritIO();
        script.environment().putAll(Map.of(
                "DB_CONTAINER", container.getContainerId(),
                "DB_USER", container.getUsername(),
                "DB_NAME", container.getDatabaseName()));
        int exit = script.start().waitFor();
        if (exit != 0) {
            throw new IllegalStateException("상가 CSV 적재 실패: " + exit);
        }
    }

    /** 상가업소번호 순서라 실행할 때마다 같은 순서입니다. */
    static List<Store> stores(JdbcTemplate jdbc) throws IOException {
        Map<String, String[]> csv = new HashMap<>();
        for (Path file : csvFiles()) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] row = csvRow(line);
                csv.putIfAbsent(row[0].strip(), row);
            }
        }
        return jdbc.query("""
                SELECT p.id, p.public_id, e.external_id, p.name, p.address, p.region
                  FROM places p JOIN place_external_refs e ON e.place_id = p.id AND e.provider = 'SBIZ'
                 ORDER BY e.external_id COLLATE "C"
                """, (rs, n) -> {
            String[] row = csv.get(rs.getString("external_id"));
            return new Store(rs.getLong("id"), rs.getString("public_id"), rs.getString("external_id"), row[1].strip(),
                    rs.getString("name"), rs.getString("address"), rs.getString("region"), row[24].strip(), row[18].strip());
        });
    }

    static String[] csvRow(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (c == ',' && !quoted) {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells.toArray(String[]::new);
    }

    /** 평가 쪽 이름 비교. 서비스 코드의 정규화가 바뀌어도 정답 기준은 그대로이도록 따로 둡니다. */
    static final class PlaceNames {

        private PlaceNames() {
        }

        static String compact(String name) {
            return name.replaceAll("\\s", "").toLowerCase(java.util.Locale.ROOT);
        }
    }
}
