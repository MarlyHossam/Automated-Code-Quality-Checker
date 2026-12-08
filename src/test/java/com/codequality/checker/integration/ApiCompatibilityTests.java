package com.codequality.checker.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

/** The original response contract is unchanged; new information is only added. Holds for any mix of implemented engines. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiCompatibilityTests {
    @Autowired
    private TestRestTemplate client;

    @Test
    void keepsOriginalFieldsAndAddsCoverageMetricsAndScore() {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        JsonNode body = client.postForObject("/api/analyze", new HttpEntity<>(
                "{\"fileName\":\"Main.java\",\"sourceCode\":\"public class Main {}\"}", headers), JsonNode.class);

        // Original contract.
        assertThat(body.path("fileName").isTextual()).isTrue();
        assertThat(body.path("totalDefects").isInt()).isTrue();
        assertThat(body.path("severityCounts").isObject()).isTrue();
        assertThat(body.path("categoryCounts").isObject()).isTrue();
        assertThat(body.path("defects").isArray()).isTrue();
        assertThat(body.path("executionTimeMs").isIntegralNumber()).isTrue();
        assertThat(body.path("engines")).isEqualTo(client.getForObject("/api/engines", JsonNode.class));

        // Additions. Engine outcomes must agree with the implementation flags in GET /api/engines, whichever
        // engines are implemented at the time: pending engines are SKIPPED and never claimed to have run.
        JsonNode engines = body.path("engines");
        JsonNode results = body.path("engineResults");
        assertThat(body.path("analysisId").isTextual()).isTrue();
        assertThat(body.path("analyzedAt").isTextual()).isTrue();
        assertThat(results).hasSize(engines.size());
        int implemented = 0;
        for (int i = 0; i < engines.size(); i++) {
            JsonNode result = results.get(i);
            assertThat(result.path("engine").asText()).isEqualTo(engines.get(i).path("id").asText());
            assertThat(result.path("durationMs").isNumber()).isTrue();
            assertThat(result.path("message").isTextual()).isTrue();
            if (engines.get(i).path("implemented").asBoolean()) {
                implemented++;
                assertThat(result.path("status").asText()).isIn("SUCCESS", "PARTIAL", "FAILED");
            } else {
                assertThat(result.path("status").asText()).isEqualTo("SKIPPED");
                assertThat(result.path("findings").asInt(-1)).isZero();
            }
        }
        assertThat(body.path("metrics").path("skippedEngines").asInt()).isEqualTo(engines.size() - implemented);
        assertThat(body.path("metrics").path("duplicatesRemoved").isInt()).isTrue();
        if (implemented == 0) {
            assertThat(body.path("status").asText()).isEqualTo("NOT_ANALYZED");
            assertThat(body.path("quality").path("score").isNull()).isTrue();
        } else {
            assertThat(body.path("status").asText()).isIn("COMPLETE", "PARTIAL", "NOT_ANALYZED");
        }
        assertThat(body.path("quality").path("breakdown")).hasSize(3);
        assertThat(body.path("quality").path("disclaimer").asText()).isNotBlank();
    }
}
