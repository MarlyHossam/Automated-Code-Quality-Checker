package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HistoryApiTests {
    private static final String BUGGY = """
            class Main {
                void check(int[] values) {
                    if (true) {}
                    int quotient = 10 / 0;
                }
            }
            """;
    private static final String FIXED = """
            class Main {
                void check(int[] values) {
                    int quotient = 10 / 2;
                }
            }
            """;

    @Autowired
    private TestRestTemplate client;

    @BeforeEach
    void clearHistory() {
        client.delete("/api/history");
    }

    @Test
    void analysisResponseIncludesScoreMetricsAndAnId() {
        JsonNode report = analyze(BUGGY);

        assertThat(report.path("id").asText()).isNotBlank();
        assertThat(report.path("analyzedAt").asText()).isNotBlank();
        assertThat(report.path("lineCount").asInt()).isEqualTo(6);
        assertThat(report.path("duplicatesRemoved").asInt(-1)).isZero();
        // One HIGH (division by zero) and one LOW (constant condition): 100 - 10 - 2.
        assertThat(report.path("qualityScore").path("score").asInt()).isEqualTo(88);
        assertThat(report.path("qualityScore").path("grade").asText()).isEqualTo("B");
        assertThat(report.path("qualityScore").path("partialCoverage").asBoolean()).isTrue();
        assertThat(report.path("engineRuns")).extracting(run -> run.path("status").asText())
                .containsExactly("COMPLETED", "COMPLETED", "SKIPPED");
        assertThat(report.path("engineRuns").get(1).path("defectsFound").asInt()).isEqualTo(2);
    }

    @Test
    void savesAnalysesNewestFirstAndReopensThemWithSource() {
        JsonNode first = analyze(BUGGY);
        JsonNode second = analyze(FIXED);

        JsonNode list = client.getForObject("/api/history", JsonNode.class);
        assertThat(list).extracting(entry -> entry.path("id").asText())
                .containsExactly(second.path("id").asText(), first.path("id").asText());
        assertThat(list.get(0).path("qualityScore").asInt()).isEqualTo(100);

        JsonNode entry = client.getForObject("/api/history/" + first.path("id").asText(), JsonNode.class);
        assertThat(entry.path("sourceCode").asText()).isEqualTo(BUGGY);
        assertThat(entry.path("report").path("totalDefects").asInt()).isEqualTo(2);
    }

    @Test
    void comparesTwoAnalyses() {
        String before = analyze(BUGGY).path("id").asText();
        String after = analyze(FIXED).path("id").asText();

        var response = client.getForEntity("/api/history/compare?baseId=" + before + "&targetId=" + after, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode comparison = response.getBody();
        assertThat(comparison.path("scoreChange").asInt()).isEqualTo(12);
        assertThat(comparison.path("totalDefectsChange").asInt()).isEqualTo(-2);
        assertThat(comparison.path("resolvedDefects").size()).isEqualTo(2);
        assertThat(comparison.path("newDefects").size()).isZero();
        assertThat(comparison.path("severityChanges").path("HIGH").asInt()).isEqualTo(-1);
    }

    @Test
    void downloadsAPdfReport() {
        String id = analyze(BUGGY).path("id").asText();

        var response = client.getForEntity("/api/history/" + id + "/report.pdf", byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo("Main-report.pdf");
        assertThat(new String(response.getBody(), 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    void returnsReadableErrorsForUnknownOrInvalidIds() {
        var missing = client.getForEntity("/api/history/00000000-0000-0000-0000-000000000000", JsonNode.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getBody().path("message").asText()).contains("No saved analysis");

        var invalid = client.getForEntity("/api/history/compare?baseId=nope&targetId=nope", JsonNode.class);
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        var missingPdf = client.getForEntity("/api/history/00000000-0000-0000-0000-000000000000/report.pdf", String.class);
        assertThat(missingPdf.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void clearsHistory() {
        analyze(FIXED);
        client.delete("/api/history");
        assertThat(client.getForObject("/api/history", JsonNode.class).size()).isZero();
    }

    private JsonNode analyze(String source) {
        var response = client.postForEntity("/api/analyze", Map.of("fileName", "Main.java", "sourceCode", source),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }
}
