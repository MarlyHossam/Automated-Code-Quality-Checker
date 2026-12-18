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
import static org.assertj.core.api.Assertions.tuple;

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
        // Custom Logic reports HIGH and LOW, and PMD reports MEDIUM and LOW.
        assertThat(report.path("totalDefects").asInt()).isEqualTo(4);
        assertThat(report.path("qualityScore").path("score").asInt()).isEqualTo(81);
        assertThat(report.path("qualityScore").path("grade").asText()).isEqualTo("B");
        assertThat(report.path("qualityScore").path("partialCoverage").isBoolean()).isTrue();
        assertThat(report.path("qualityScore").path("partialCoverage").asBoolean()).isFalse();
        assertThat(report.path("engineRuns")).extracting(run -> tuple(run.path("id").asText(),
                        run.path("status").asText(), run.path("defectsFound").asInt()))
                .containsExactly(tuple("JAVA_COMPILER", "COMPLETED", 0), tuple("CUSTOM_LOGIC", "COMPLETED", 2),
                        tuple("PMD_CPD", "COMPLETED", 2));
    }

    @Test
    void savesAnalysesNewestFirstAndReopensThemWithSource() {
        JsonNode first = analyze(BUGGY);
        JsonNode second = analyze(FIXED);

        JsonNode list = client.getForObject("/api/history", JsonNode.class);
        assertThat(list).extracting(entry -> entry.path("id").asText())
                .containsExactly(second.path("id").asText(), first.path("id").asText());
        assertThat(list.get(0).path("qualityScore").asInt()).isEqualTo(98);

        JsonNode entry = client.getForObject("/api/history/" + first.path("id").asText(), JsonNode.class);
        assertThat(entry.path("sourceCode").asText()).isEqualTo(BUGGY);
        assertThat(entry.path("report").path("fileName").asText()).isEqualTo("Main.java");
        assertThat(entry.path("report").path("totalDefects").asInt()).isEqualTo(4);
        assertThat(entry.path("report")).isEqualTo(first);
    }

    @Test
    void preservesProvisionalCoverageAndExplicitNullsAcrossHistory() {
        String before = analyze(BUGGY).path("id").asText();
        JsonNode report = analyze(BUGGY.replace(" / 0;", " / 0"));
        String id = report.path("id").asText();
        var quality = report.path("qualityScore");
        assertThat(quality.path("score").asInt(-1)).isEqualTo(88);
        assertThat(report.path("defects")).extracting(finding -> tuple(
                        finding.path("name").asText(), finding.path("category").asText(),
                        finding.path("severity").asText(), finding.path("engine").asText(),
                        finding.path("lineNumber").asInt(), finding.path("columnNumber").asInt()))
                .containsExactlyInAnyOrder(
                        tuple("Constant condition", "LOGIC", "LOW", "CUSTOM_LOGIC", 3, 13),
                        tuple("Missing Semicolon", "SYNTAX", "HIGH", "JAVA_COMPILER", 4, 30));
        assertThat(quality.path("grade").isNull()).isTrue();
        assertThat(quality.path("partialCoverage").asBoolean()).isTrue();
        JsonNode list = client.getForObject("/api/history", JsonNode.class);
        assertThat(list.get(0).path("partialCoverage").asBoolean()).isTrue();
        assertThat(list.get(0).path("grade").isNull()).isTrue();
        assertThat(list.get(1).path("partialCoverage").asBoolean(true)).isFalse();
        assertThat(client.getForObject("/api/history/" + id, JsonNode.class).path("report")).isEqualTo(report);
        JsonNode comparison = client.getForObject("/api/history/compare?baseId=" + before + "&targetId=" + id,
                JsonNode.class);
        assertThat(comparison.path("target")).isEqualTo(list.get(0));
        assertThat(comparison.path("scoreChange").isNull()).isTrue();
    }

    @Test
    void comparesTwoAnalyses() {
        String before = analyze(BUGGY).path("id").asText();
        String after = analyze(FIXED).path("id").asText();

        var response = client.getForEntity("/api/history/compare?baseId=" + before + "&targetId=" + after, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode comparison = response.getBody();
        assertThat(comparison.path("scoreChange").asInt()).isEqualTo(17);
        assertThat(comparison.path("totalDefectsChange").asInt()).isEqualTo(-3);
        assertThat(comparison.path("resolvedDefects").size()).isEqualTo(3);
        assertThat(comparison.path("newDefects").size()).isZero();
        assertThat(comparison.path("unchangedDefects").asInt()).isEqualTo(1);
        assertThat(comparison.path("severityChanges").path("HIGH").asInt()).isEqualTo(-1);
        assertThat(comparison.path("severityChanges").path("MEDIUM").asInt()).isEqualTo(-1);
        assertThat(comparison.path("severityChanges").path("LOW").asInt()).isEqualTo(-1);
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
