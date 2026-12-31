package com.project.rampway.stowage.v74;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.assertFalse;

// 별도로 제공한 작업 스냅샷만 읽어 재배치 성능과 검증 결과를 측정한다.
@EnabledIfEnvironmentVariable(named = "RAMPWAY_RETAINED_BENCHMARK", matches = ".+")
class RetainedPlacementBenchmarkTest {
    @Test
    void replaysCapturedInput() throws Exception {
        var json = new ObjectMapper();
        var input = json.readTree(Files.readString(Path.of(System.getenv("RAMPWAY_RETAINED_BENCHMARK"))));
        long started = System.nanoTime();
        var result = new V74PlacementAdapter(json, new StowageEngineService(json)).request("recommend", input);
        System.out.println("Retained placement elapsed ms: " + (System.nanoTime() - started) / 1_000_000);
        assertFalse(result.path("candidates").isEmpty());
    }
}
