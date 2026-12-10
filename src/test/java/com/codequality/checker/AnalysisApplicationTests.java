package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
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
                {"fileName":"Main.java","sourceCode":"public class Main {}"}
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
            assertThat(engine.path("implemented").asBoolean()).isTrue();
        });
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
                        System.out.println(quotient + remainder + floatingPoint + safe);
                    }
                }
                """));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report.path("totalDefects").asInt()).isEqualTo(4);
        assertThat(report.path("categoryCounts").path("LOGIC").asInt()).isEqualTo(4);
        var findings = report.path("defects");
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
    void reportsTheFivePreviouslyFailedManualCases() {
        assertFindings("class Sample { void check() { int unused = 5; } }",
                "PMD_CPD|Unused local variable");
        assertFindings("class Sample { void check(boolean ready) { if (ready) {} } }",
                "CUSTOM_LOGIC|Empty conditional branch");
        assertFindings("class Sample { int divide() { int divisor = 0; return 10 / divisor; } }",
                "CUSTOM_LOGIC|Division by zero");
        assertFindings("class Sample { int Bad_Name() { return 1; } }",
                "PMD_CPD|Invalid method naming");
        assertFindings("class Sample { void check(boolean ready) { int unused = 5; if (ready) {} } }",
                "PMD_CPD|Unused local variable", "CUSTOM_LOGIC|Empty conditional branch");
        assertFindings("class Sample { int divide() { int divisor = 0; divisor = 2; return 10 / divisor; } }");
    }

    private void assertFindings(String source, String... expected) {
        var response = post(Map.of("fileName", "Sample.java", "sourceCode", source));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("defects"))
                .extracting(finding -> finding.path("engine").asText() + "|" + finding.path("name").asText())
                .containsExactlyInAnyOrder(expected);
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
    void reportsLogicFindingsAlongsideMissingSemicolonsAtOriginalLocations() {
        String statement = "        int n = 10 / 0 /* missing semicolon */ if (false) {}";
        var response = post(Map.of("fileName", "Main.java", "sourceCode", """
                class Main {
                    void check(int[] values) {
                %s
                        for (int i = 0; i <= values.length; i++) {
                            System.out.println(n + values[i])
                        }
                    }
                }
                """.formatted(statement)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report.path("defects").findValuesAsText("name")).containsExactlyInAnyOrder(
                "Missing Semicolon", "Missing Semicolon", "Division by zero", "Constant condition",
                "Potential array index out of bounds");
        assertThat(report.path("defects")).anySatisfy(finding -> {
            assertThat(finding.path("name").asText()).isEqualTo("Constant condition");
            assertThat(finding.path("lineNumber").asInt()).isEqualTo(3);
            assertThat(finding.path("columnNumber").asInt()).isEqualTo(statement.indexOf("false") + 1);
        });
        assertThat(report.path("engineRuns")).anySatisfy(run -> {
            assertThat(run.path("id").asText()).isEqualTo("CUSTOM_LOGIC");
            assertThat(run.path("status").asText()).isEqualTo("PARTIAL");
            assertThat(run.path("defectsFound").asInt()).isEqualTo(3);
        });
    }

    @Test
    void keepsFindingsFromAllEnginesWhenASemicolonIsMissing() {
        String source = """
                class Sample {
                    int n = "five" void Bad_Name() { int unused = 5; if (false) {} }
                    int read() { return missing; }
                }
                """;
        var response = post(Map.of("fileName", "Sample.java", "sourceCode", source));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var report = response.getBody();
        assertThat(report.path("defects")).extracting(finding ->
                        finding.path("engine").asText() + "|" + finding.path("name").asText())
                .containsExactlyInAnyOrder("JAVA_COMPILER|Missing Semicolon", "JAVA_COMPILER|Incompatible Types",
                        "JAVA_COMPILER|Unresolved Variable", "CUSTOM_LOGIC|Constant condition",
                        "PMD_CPD|Invalid method naming", "PMD_CPD|Unused local variable");
        assertThat(report.path("defects")).anySatisfy(finding -> {
            assertThat(finding.path("name").asText()).isEqualTo("Unused local variable");
            assertThat(finding.path("lineNumber").asInt()).isEqualTo(2);
            assertThat(finding.path("columnNumber").asInt()).isEqualTo(source.lines().toList().get(1).indexOf("unused") + 1);
        });
        assertThat(report.path("engineRuns")).allSatisfy(run ->
                assertThat(run.path("status").asText()).isEqualTo("PARTIAL"));
    }

    @Test
    void reportsLogicFindingsFromStatementsRecoveredAfterOtherSyntaxErrors() {
        var response = post(Map.of("fileName", "Main.java", "sourceCode", """
                class Main {
                    void check() {
                        int invalid = ;
                        if (false) {}
                    }
                }
                """));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("defects")).anyMatch(finding ->
                finding.path("engine").asText().equals("JAVA_COMPILER"));
        assertThat(response.getBody().path("defects")).anySatisfy(finding -> {
            assertThat(finding.path("engine").asText()).isEqualTo("CUSTOM_LOGIC");
            assertThat(finding.path("name").asText()).isEqualTo("Constant condition");
            assertThat(finding.path("lineNumber").asInt()).isEqualTo(4);
        });
    }

    @Test
    void skipsCustomLogicChecksWhenSourceCannotBeParsed() {
        var response = post(Map.of("fileName", "Main.java", "sourceCode", "class Main {"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("totalDefects").asInt(-1)).isEqualTo(1);
        assertThat(response.getBody().path("defects")).singleElement()
                .satisfies(finding -> assertThat(finding.path("engine").asText()).isEqualTo("JAVA_COMPILER"));
        assertThat(response.getBody().path("engineRuns")).anySatisfy(run -> {
            assertThat(run.path("id").asText()).isEqualTo("CUSTOM_LOGIC");
            assertThat(run.path("status").asText()).isEqualTo("SKIPPED");
        });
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
