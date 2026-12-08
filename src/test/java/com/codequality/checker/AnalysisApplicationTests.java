package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AnalysisApplicationTests {
    @Autowired
    private TestRestTemplate client;

    @Test
    void startsAndServesTheFrontend() {
        var home = client.getForEntity("/", String.class);
        assertThat(home.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(home.getBody()).contains("Code Analyzer", "Analysis Report", "/js/app.js");
        assertThat(client.getForEntity("/js/app.js", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void returnsCountsAndCoverageForAValidRequest() {
        var response = post("""
                {"fileName":"Main.java","sourceCode":"/** Application entry type. */ public class Main {}"}
                """);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.path("fileName").asText()).isEqualTo("Main.java");
        assertThat(body.path("totalDefects").asInt(-1)).isZero();
        assertThat(body.path("defects").isArray()).isTrue();
        assertThat(body.path("defects").size()).isZero();
        assertThat(body.path("executionTimeMs").asLong(-1)).isNotNegative();
        for (var severity : com.codequality.checker.model.Severity.values()) {
            assertThat(body.path("severityCounts").path(severity.name()).asInt(-1)).isZero();
        }
        for (var category : com.codequality.checker.model.DefectType.values()) {
            assertThat(body.path("categoryCounts").path(category.name()).asInt(-1)).isZero();
        }
        assertThat(body.path("engines")).isEqualTo(client.getForObject("/api/engines", JsonNode.class));
        assertThat(body.path("qualityScore").path("score").asInt(-1)).isEqualTo(100);
        assertThat(body.path("qualityScore").path("partialCoverage").isBoolean()).isTrue();
        assertThat(body.path("qualityScore").path("partialCoverage").asBoolean()).isFalse();
        assertThat(body.path("engineRuns")).extracting(run -> run.path("status").asText())
                .containsExactly("COMPLETED", "COMPLETED", "COMPLETED");
    }

    @Test
    void reportsAllThreeEngineOwnersAndActualImplementationStatus() {
        var response = client.getForEntity("/api/engines", JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var engines = response.getBody();
        assertThat(engines).isNotNull();
        assertThat(engines.isArray()).isTrue();
        assertThat(engines).extracting(engine -> engine.path("id").asText())
                .containsExactly("JAVA_COMPILER", "CUSTOM_LOGIC", "PMD_CPD");
        assertThat(engines).extracting(engine -> engine.path("owner").asText())
                .containsExactly("Marly", "Mahmoud", "Zyad");
        assertThat(engines).allSatisfy(engine -> {
            assertThat(engine.path("name").asText()).isNotBlank();
            assertThat(engine.path("purpose").asText()).isNotBlank();
            assertThat(engine.path("implemented").isBoolean()).isTrue();
        });
        assertThat(engines).extracting(engine -> engine.path("implemented").asBoolean())
                .containsExactly(true, true, true);
    }

    @Test
    void reportsCustomLogicFindingsWithSourceLocations() {
        var response = post(Map.of("fileName", "Main.java", "sourceCode", """
                class Main {
                    void check(int[] values) {
                        if ((false)) {}
                        for (int i = 0; i <= values.length; i++) {
                            System.out.println(values[i]);
                        }
                        for (int i = 0; i < values.length; i++) {
                            System.out.println(values[i]);
                        }
                        int quotient = 10 / (-0x0);
                        long remainder = 9L % 0b0L;
                        double floatingPoint = 10.0 / 0;
                        int safe = 10 / 2;
                    }
                }
                """));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report.path("totalDefects").asInt()).isEqualTo(9);
        assertThat(report.path("categoryCounts").path("LOGIC").asInt()).isEqualTo(5);
        var findings = StreamSupport.stream(report.path("defects").spliterator(), false)
                .filter(finding -> finding.path("engine").asText().equals("CUSTOM_LOGIC"))
                .toList();
        assertThat(findings).extracting(finding -> finding.path("name").asText())
                .containsExactly("Constant condition", "Potential array index out of bounds",
                        "Division by zero", "Division by zero");
        assertThat(findings).extracting(finding -> finding.path("lineNumber").asInt())
                .containsExactly(3, 4, 10, 11);
        assertThat(findings).allSatisfy(finding -> {
            assertThat(finding.path("engine").asText()).isEqualTo("CUSTOM_LOGIC");
            assertThat(finding.path("columnNumber").asInt()).isPositive();
            assertThat(finding.path("suggestedSolution").asText()).isNotBlank();
        });
    }

    @Test
    void leavesCompilerDetectedUnreachableCodeToTheCompilerEngine() {
        var response = post(Map.of("fileName", "Main.java", "sourceCode", """
                class Main {
                    void check() {
                        while (false) {}
                        for (; false; ) {}
                        return;
                        System.out.println("Unreachable");
                    }
                }
                """));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("defects"))
                .noneMatch(finding -> finding.path("engine").asText().equals("CUSTOM_LOGIC"));
    }

    @Test
    void reportsCustomLogicFailureWhenSourceCannotBeParsed() {
        var response = post(Map.of("fileName", "Main.java", "sourceCode", "class Main {"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report.path("totalDefects").asInt(-1)).isEqualTo(1);
        assertThat(report.path("defects")).singleElement()
                .satisfies(finding -> assertThat(finding.path("engine").asText()).isEqualTo("JAVA_COMPILER"));
        assertThat(report.path("engineRuns")).filteredOn(run -> run.path("id").asText().equals("CUSTOM_LOGIC"))
                .singleElement().satisfies(run -> {
                    assertThat(run.path("status").asText()).isEqualTo("FAILED");
                    assertThat(run.path("defectsFound").asInt(-1)).isZero();
                    assertThat(run.path("message").asText())
                            .isEqualTo("The source could not be parsed, so logic checks were not run.");
                });
        assertThat(report.path("qualityScore").path("score").asInt(-1)).isEqualTo(90);
        assertThat(report.path("qualityScore").path("partialCoverage").asBoolean()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"fileName\":\"../Main.java\",\"sourceCode\":\"class Main {}\"}",
            "{\"fileName\":\"Main.txt\",\"sourceCode\":\"class Main {}\"}",
            "{\"fileName\":\"Main.java\",\"sourceCode\":\"   \"}"
    })
    void rejectsInvalidFields(String json) {
        var response = post(json);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().path("fields").isObject()).isTrue();
    }

    @Test
    void rejectsMalformedJson() {
        var response = post("{");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().path("message").asText()).contains("valid JSON");
    }

    private org.springframework.http.ResponseEntity<JsonNode> post(Object body) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.postForEntity("/api/analyze", new HttpEntity<>(body, headers),
                com.fasterxml.jackson.databind.JsonNode.class);
    }
}
