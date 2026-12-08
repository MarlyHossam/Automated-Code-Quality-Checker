package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CompilerActivationApiTests {
    @Autowired
    private TestRestTemplate client;

    @ParameterizedTest(name = "{0}")
    @MethodSource("analysisCases")
    void reportsLiveCompilerAndLogicFindings(String scenario, String source, String compilerStatus,
                                            String coverageNote, String logicStatus, String pmdStatus,
                                            List<Finding> expected) {
        var report = analyze(source);
        var findings = report.path("defects");
        assertThat(findings).hasSize(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            var wanted = expected.get(i);
            var actual = findings.get(i);
            assertThat(actual.path("engine").asText()).isEqualTo(wanted.engine());
            assertThat(actual.path("name").asText()).isEqualTo(wanted.name());
            assertThat(actual.path("category").asText()).isEqualTo(wanted.category());
            assertThat(actual.path("severity").asText()).isEqualTo(wanted.severity());
            assertThat(actual.path("fileName").asText()).isEqualTo("Main.java");
            assertThat(actual.path("lineNumber").asInt()).isEqualTo(wanted.line());
            assertThat(actual.path("columnNumber").asInt()).isEqualTo(wanted.column());
            assertThat(actual.path("description").asText()).isEqualTo(wanted.description());
            assertThat(actual.path("suggestedSolution").asText()).isNotBlank();
        }
        assertThat(report.path("totalDefects").asInt(-1)).isEqualTo(expected.size());
        assertThat(report.path("duplicatesRemoved").asInt(-1)).isZero();
        for (String severity : List.of("HIGH", "MEDIUM", "LOW")) {
            assertThat(report.path("severityCounts").path(severity).asLong(-1))
                    .isEqualTo(expected.stream().filter(finding -> severity.equals(finding.severity())).count());
        }
        for (String category : List.of("SYNTAX", "VARIABLE_DATA", "LOGIC", "MAINTAINABILITY")) {
            assertThat(report.path("categoryCounts").path(category).asLong(-1))
                    .isEqualTo(expected.stream().filter(finding -> category.equals(finding.category())).count());
        }

        var runs = report.path("engineRuns");
        assertThat(runs).extracting(run -> run.path("id").asText())
                .containsExactly("JAVA_COMPILER", "CUSTOM_LOGIC", "PMD_CPD");
        var compilerRun = runs.get(0);
        assertThat(compilerRun.path("status").asText()).isEqualTo(compilerStatus);
        assertThat(compilerRun.path("defectsFound").asLong(-1))
                .isEqualTo(expected.stream().filter(finding -> "JAVA_COMPILER".equals(finding.engine())).count());
        if (coverageNote == null) {
            assertThat(compilerRun.path("message").isNull()).isTrue();
        } else {
            assertThat(compilerRun.path("message").asText()).contains(coverageNote);
        }
        var logicRun = runs.get(1);
        assertThat(logicRun.path("status").asText()).isEqualTo(logicStatus);
        assertThat(logicRun.path("defectsFound").asLong(-1))
                .isEqualTo(expected.stream().filter(finding -> "CUSTOM_LOGIC".equals(finding.engine())).count());
        if ("FAILED".equals(logicStatus)) {
            assertThat(logicRun.path("message").asText())
                    .isEqualTo("The source could not be parsed, so logic checks were not run.");
        } else {
            assertThat(logicRun.path("message").isNull()).isTrue();
        }
        var pmdRun = runs.get(2);
        assertThat(pmdRun.path("status").asText()).isEqualTo(pmdStatus);
        assertThat(pmdRun.path("defectsFound").asLong(-1))
                .isEqualTo(expected.stream().filter(finding -> "PMD_CPD".equals(finding.engine())).count());
        if ("PARTIAL".equals(pmdStatus)) {
            assertThat(pmdRun.path("message").asText()).isEqualTo(
                    "PMD rules were not applied because the source could not be parsed; duplication results are included.");
        } else {
            assertThat(pmdRun.path("message").isNull()).isTrue();
        }

        int penalty = expected.stream().mapToInt(finding -> switch (finding.severity()) {
            case "HIGH" -> 10;
            case "MEDIUM" -> 5;
            case "LOW" -> 2;
            default -> throw new IllegalArgumentException(finding.severity());
        }).sum();
        var score = report.path("qualityScore");
        assertThat(score.path("penalty").asInt(-1)).isEqualTo(penalty);
        assertThat(score.path("score").asInt(-1)).isEqualTo(Math.max(0, 100 - penalty));
        assertThat(score.path("partialCoverage").isBoolean()).isTrue();
        assertThat(score.path("partialCoverage").asBoolean())
                .isEqualTo(!"COMPLETED".equals(compilerStatus)
                        || !"COMPLETED".equals(logicStatus) || !"COMPLETED".equals(pmdStatus));
    }

    @Test
    void savesCompilerReportAndExportsItsFindingAndSuggestionInPdf() throws Exception {
        String source = "class Main {\n    int n = 1\n}\n";
        var report = analyze(source);
        String route = "/api/history/" + report.path("id").asText();

        var history = client.getForObject(route, JsonNode.class);
        assertThat(history.path("sourceCode").asText()).isEqualTo(source);
        assertThat(history.path("report")).isEqualTo(report);

        var pdf = client.getForEntity(route + "/report.pdf", byte[].class);
        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        var reader = new PdfReader(pdf.getBody());
        try {
            var extractor = new PdfTextExtractor(reader);
            var text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            assertThat(text.toString().replaceAll("\\s+", " "))
                    .contains("Java Compiler Engine", "Missing Semicolon", "2:14", "Partial coverage",
                            "Suggested solution: Add the required semicolon at the appropriate statement or declaration boundary.");
        } finally {
            reader.close();
        }
    }

    private JsonNode analyze(String source) {
        var response = client.postForEntity("/api/analyze", Map.of("fileName", "Main.java", "sourceCode", source),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    private static Stream<Arguments> analysisCases() {
        String syntaxNote = "Semantic analysis was skipped because of syntax errors.";
        String missingVariable = "cannot find symbol\n  symbol:   variable missing\n  location: class Main";
        String typeMismatch = "incompatible types: java.lang.String cannot be converted to int";
        var constantCondition = new Finding("CUSTOM_LOGIC", "Constant condition", "LOGIC", "LOW", 2, 20,
                "This if condition is always false.");
        var emptyBranch = new Finding("PMD_CPD", "Empty conditional branch", "LOGIC", "MEDIUM", 2, 16,
                "Empty if statement");
        return Stream.of(
                Arguments.of("valid Java", "public class Main {}", "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(new Finding("PMD_CPD", "Missing documentation", "MAINTAINABILITY", "LOW", 1, 8,
                                "Public class Main is missing Javadoc."))),
                Arguments.of("missing semicolon", "class Main { int n = 1 }", "PARTIAL", syntaxNote, "FAILED", "PARTIAL",
                        List.of(compiler("Missing Semicolon", "SYNTAX", 1, 23, "';' expected"))),
                Arguments.of("undefined variable", "class Main { int m() { return missing; } }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(compiler("Unresolved Variable", "VARIABLE_DATA", 1, 31, missingVariable))),
                Arguments.of("uninitialized variable", "class Main { int m() { int n; return n; } }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(compiler("Uninitialized Variable", "VARIABLE_DATA", 1, 38,
                                "variable n might not have been initialized"))),
                Arguments.of("incompatible types", "class Main { void m() { int n; n = \"x\"; } }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(unusedLocal(29), compiler("Incompatible Types", "VARIABLE_DATA", 1, 36, typeMismatch))),
                Arguments.of("missing return", "class Main { int m() {} }", "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(compiler("Missing Return Statement", "LOGIC", 1, 23, "missing return statement"))),
                Arguments.of("unreachable statement", "class Main { void m() { return; int n = 1; } }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(compiler("Compiler-Detected Unreachable Code", "LOGIC", 1, 37, "unreachable statement"),
                                unusedLocal(37))),
                Arguments.of("multiple semantic errors", "class Main { int a = missing; int b = \"x\"; }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(compiler("Unresolved Variable", "VARIABLE_DATA", 1, 22, missingVariable),
                                compiler("Incompatible Types", "VARIABLE_DATA", 1, 39, typeMismatch))),
                Arguments.of("distinct same-line compiler findings", "class Main { int a = missing; int b = absent; }",
                        "COMPLETED", null, "COMPLETED", "COMPLETED", List.of(
                                compiler("Unresolved Variable", "VARIABLE_DATA", 1, 22, missingVariable),
                                compiler("Unresolved Variable", "VARIABLE_DATA", 1, 39,
                                        missingVariable.replace("missing", "absent")))),
                Arguments.of("mixed syntax and semantic errors",
                        "class Main {\n    int n = 1\n    int m() { return missing; }\n}",
                        "PARTIAL", syntaxNote, "FAILED", "PARTIAL",
                        List.of(compiler("Missing Semicolon", "SYNTAX", 2, 14, "';' expected"))),
                Arguments.of("unavailable dependency",
                        "import org.springframework.stereotype.Component;\n@Component class Main {}", "PARTIAL",
                        "files or libraries unavailable in single-file analysis", "COMPLETED", "COMPLETED",
                        List.of(compiler("Unresolved Package", "VARIABLE_DATA", 1, 38,
                                        "package org.springframework.stereotype does not exist"),
                                compiler("Unresolved Type", "VARIABLE_DATA", 2, 2,
                                        "cannot find symbol\n  symbol: class Component"))),
                Arguments.of("compilable Custom Logic finding",
                        "class Main {\n    void m() { if (false) {} }\n}", "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(emptyBranch, constantCondition)),
                Arguments.of("independent compiler and Custom Logic findings",
                        "class Main {\n    void m() { if (false) {} }\n    int n = \"x\";\n}",
                        "COMPLETED", null, "COMPLETED", "COMPLETED",
                        List.of(emptyBranch, constantCondition,
                                compiler("Incompatible Types", "VARIABLE_DATA", 3, 13, typeMismatch)))
        );
    }

    private static Finding compiler(String name, String category, int line, int column, String description) {
        return new Finding("JAVA_COMPILER", name, category, "HIGH", line, column, description);
    }

    private static Finding unusedLocal(int column) {
        return new Finding("PMD_CPD", "Unused local variable", "VARIABLE_DATA", "LOW", 1, column,
                "Avoid unused local variables such as 'n'.");
    }

    private record Finding(String engine, String name, String category, String severity,
                           int line, int column, String description) {
    }
}
