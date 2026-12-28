package com.pickong.placeimport.application.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.DockerClientFactory;

/** 측정 결과를 backend/build/reports/place-match/{이름}/ 에 남깁니다. 이름은 MATCH_EVAL_LABEL (기본 baseline)입니다. */
final class MatchEvalReport {

    private MatchEvalReport() {
    }

    static Path write(String file, String content) throws IOException {
        Path dir = Path.of("build", "reports", "place-match", env("MATCH_EVAL_LABEL", "baseline"));
        Files.createDirectories(dir);
        Path path = dir.resolve(file);
        Files.writeString(path, content);
        System.out.println("측정 결과: " + path.toAbsolutePath());
        return path;
    }

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    /** 같은 조건으로 다시 쟀는지 확인할 수 있게 결과마다 붙이는 실험 조건 */
    static String conditions(JdbcTemplate jdbc) throws IOException, InterruptedException {
        var docker = DockerClientFactory.instance().client().infoCmd().exec();
        StringBuilder text = new StringBuilder("## 실험 조건\n\n| 항목 | 값 |\n|---|---|\n");
        row(text, "측정 시각", LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
        row(text, "코드", run("git", "rev-parse", "--short", "HEAD") + (run("git", "status", "--porcelain", "--", "src/main").isEmpty()
                ? " (src/main 변경 없음)" : " + 커밋하지 않은 src/main 변경"));
        row(text, "호스트", System.getProperty("os.name") + " " + System.getProperty("os.arch")
                + ", 논리 코어 " + Runtime.getRuntime().availableProcessors() + ", Java " + Runtime.version());
        row(text, "Docker 할당", docker.getNCPU() + "코어, " + docker.getMemTotal() / 1024 / 1024 + "MB, 실행 중인 컨테이너 "
                + docker.getContainersRunning() + "개");
        row(text, "PostgreSQL", jdbc.queryForObject("SELECT version()", String.class));
        row(text, "PostGIS", jdbc.queryForObject("SELECT PostGIS_Lib_Version()", String.class));
        for (String setting : new String[] {"shared_buffers", "work_mem", "effective_cache_size", "random_page_cost",
                "max_parallel_workers_per_gather", "jit", "server_encoding"}) {
            row(text, setting, jdbc.queryForObject("SELECT current_setting(?)", String.class, setting));
        }
        row(text, "DB 로케일", jdbc.queryForObject(
                "SELECT datcollate FROM pg_database WHERE datname = current_database()", String.class));
        row(text, "장소 수", jdbc.queryForObject("SELECT count(*) FROM places", String.class));
        return text.append('\n').toString();
    }

    private static void row(StringBuilder text, String name, String value) {
        text.append("| ").append(name).append(" | ").append(value).append(" |\n");
    }

    private static String run(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes()).strip();
        process.waitFor();
        return output;
    }
}
