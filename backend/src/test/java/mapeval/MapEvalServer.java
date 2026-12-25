package mapeval;

import com.pickong.PickongApplication;
import com.pickong.common.security.CurrentUser;
import com.pickong.common.security.LoginUser;
import com.pickong.place.domain.policy.MapCells;
import com.pickong.place.domain.policy.MapGridPolicy;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 대표 장소 비교 실험용 서버. 실제 앱에 실험용 조회 하나를 더해 띄웁니다. 테스트 소스라 배포 jar에는 들어가지 않습니다.
 * com.pickong 밖에 두어 다른 통합 테스트의 컴포넌트 검색에도 잡히지 않습니다.
 * 실행: ./gradlew bootTestRun (준비와 환경 변수는 scripts/map-eval/README.md)
 */
public class MapEvalServer {

    public static void main(String[] args) {
        new SpringApplicationBuilder(PickongApplication.class, RepresentativeController.class).run(args);
    }

    record Representative(String id, String name, String address, double lat, double lng, String category, String cell, int rank) {
    }

    record Representatives(List<Representative> places) {
    }

    @RestController
    static class RepresentativeController {

        private static final Path SQL_DIR = Path.of(System.getenv().getOrDefault("MAP_EVAL_SQL", "scripts/map-eval/representative"));
        private static final Map<String, String> RANKS = Map.of("md5", "md5(public_id::text)::uuid", "uuid", "public_id");

        private final NamedParameterJdbcTemplate jdbc;
        private final Map<String, String> statements = new ConcurrentHashMap<>();

        RepresentativeController(JdbcTemplate jdbc) {
            this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        }

        @GetMapping("/places/eval-representatives")
        Representatives find(
                @RequestParam double[] bbox, @RequestParam int zoom, @RequestParam(defaultValue = "1") int n,
                @RequestParam(defaultValue = "row_number") String sql, @RequestParam(defaultValue = "uuid") String rank,
                @RequestParam(defaultValue = "true") boolean fast, @RequestParam(required = false) String category,
                @CurrentUser LoginUser viewer) {
            double cell = MapGridPolicy.cellSizeAtZoom(zoom);
            MapCells cells = MapCells.covering(bbox[0], bbox[1], bbox[2], bbox[3], cell);
            Map<String, Object> values = new HashMap<>(Map.of(
                    "west", cells.west(), "south", cells.south(), "east", cells.east(), "north", cells.north(),
                    "cell", cell, "minx", (int) cells.minX(), "maxx", (int) cells.maxX(),
                    "miny", (int) cells.minY(), "maxy", (int) cells.maxY(), "n", n));
            values.putAll(Map.of("vwest", bbox[0], "vsouth", bbox[1], "veast", bbox[2], "vnorth", bbox[3],
                    "viewer", viewer.userId()));
            values.put("category", category);
            // 문자열("{...}")로 넘기면 DB가 줄마다 다시 배열로 바꿔 두 배 느려집니다. 배열 그대로 넘깁니다
            values.put("lats", LongStream.rangeClosed(cells.minY(), cells.maxY() + 1)
                    .mapToDouble(y -> 2 * Math.toDegrees(Math.atan(Math.exp(Math.toRadians(y * cell)))) - 90)
                    .toArray());
            String statement = statements.computeIfAbsent(String.join("|", sql, rank, "" + fast), key -> load(sql, rank, fast));
            return new Representatives(jdbc.query(statement, values, (rs, row) -> new Representative(
                    rs.getString("public_id"), rs.getString("name"), rs.getString("address"), rs.getDouble("lat"), rs.getDouble("lng"),
                    rs.getString("category"), zoom + ":" + rs.getInt("x") + ":" + rs.getInt("y"), rs.getInt("rn"))));
        }

        private static String load(String sql, String rank, boolean fast) {
            if (!sql.matches("[a-z_]+")) {
                throw new IllegalArgumentException(sql);
            }
            String text = read(sql).replace("{{spots}}", read(fast ? "_spots_fast" : "_spots"))
                    .replace("{{detail}}", read("_detail")).replace("{{rank}}", RANKS.get(rank));
            return Arrays.stream(text.split("\n")).filter(line -> !line.startsWith("--")).collect(Collectors.joining("\n"));
        }

        private static String read(String name) {
            try {
                return Files.readString(SQL_DIR.resolve(name + ".sql")).strip();
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
    }
}
