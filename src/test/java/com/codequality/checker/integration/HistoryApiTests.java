package com.codequality.checker.integration;

import com.codequality.checker.analyzer.compiler.JavaCompilerAnalyzer;
import com.codequality.checker.analyzer.logic.CustomLogicAnalyzer;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static com.codequality.checker.integration.TestDefects.defect;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * End-to-end history, comparison and PDF endpoints. Two engine components are Mockito spies so the tests can
 * simulate implemented engines without touching the real (placeholder) engine classes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HistoryApiTests {
    @Autowired
    private TestRestTemplate client;

    @MockitoSpyBean
    private JavaCompilerAnalyzer compiler;

    @MockitoSpyBean
    private CustomLogicAnalyzer logic;

    @Test
    void savesListsReopensComparesExportsAndDeletesAnalyses() {
        doReturn(true).when(compiler).isImplemented();
        doReturn(List.of(defect("Missing semicolon", DefectType.SYNTAX, Severity.HIGH, 1, "Add a semicolon.")))
                .when(compiler).analyze(anyString(), anyString());
        doReturn(true).when(logic).isImplemented();
        doReturn(List.of(defect("Unused variable", DefectType.VARIABLE_DATA, Severity.LOW, 1, "x is never read.")))
                .when(logic).analyze(anyString(), anyString());

        JsonNode first = analyze("History.java", "class History { int x }");
        assertThat(first.path("status").asText()).isEqualTo("PARTIAL");
        assertThat(first.path("quality").path("score").asInt()).isEqualTo(89);
        UUID firstId = UUID.fromString(first.path("analysisId").asText());

        // The syntax error is fixed in the second version.
        doReturn(List.of()).when(compiler).analyze(anyString(), anyString());
        JsonNode second = analyze("History.java", "class History { int x; }");
        UUID secondId = UUID.fromString(second.path("analysisId").asText());

        JsonNode list = client.getForObject("/api/analyses", JsonNode.class);
        assertThat(list.get(0).path("id").asText()).isEqualTo(secondId.toString());
        JsonNode summary = find(list, firstId);
        assertThat(summary.path("fileName").asText()).isEqualTo("History.java");
        assertThat(summary.path("score").asInt()).isEqualTo(89);
        assertThat(summary.path("totalDefects").asInt()).isEqualTo(2);
        assertThat(summary.path("highCount").asInt()).isEqualTo(1);
        assertThat(summary.path("analyzedAt").asText()).isNotBlank();

        JsonNode stored = client.getForObject("/api/analyses/" + firstId, JsonNode.class);
        assertThat(stored.path("sourceCode").asText()).isEqualTo("class History { int x }");
        assertThat(stored.path("report")).isEqualTo(first);

        JsonNode comparison = client.getForObject(
                "/api/analyses/compare?baseId=" + firstId + "&targetId=" + secondId, JsonNode.class);
        assertThat(comparison.path("scoreChange").asInt()).isEqualTo(10);
        assertThat(comparison.path("totalDefectChange").asInt()).isEqualTo(-1);
        assertThat(comparison.path("severityChanges").path("HIGH").asInt()).isEqualTo(-1);
        assertThat(comparison.path("resolvedDefects").get(0).path("name").asText()).isEqualTo("Missing semicolon");
        assertThat(comparison.path("unchangedDefects").asInt()).isEqualTo(1);

        ResponseEntity<byte[]> pdf = client.getForEntity("/api/analyses/" + firstId + "/report.pdf", byte[].class);
        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(pdf.getHeaders().getContentDisposition().getFilename()).isEqualTo("History.java-report.pdf");
        assertThat(new String(pdf.getBody(), 0, 5)).isEqualTo("%PDF-");

        var deleted = client.exchange("/api/analyses/" + firstId, HttpMethod.DELETE, null, Void.class);
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertNotFound(client.getForEntity("/api/analyses/" + firstId, JsonNode.class));
        assertNotFound(client.exchange("/api/analyses/" + firstId, HttpMethod.DELETE, null, JsonNode.class));
        assertNotFound(client.getForEntity("/api/analyses/" + firstId + "/report.pdf", JsonNode.class));
        assertNotFound(client.getForEntity(
                "/api/analyses/compare?baseId=" + firstId + "&targetId=" + secondId, JsonNode.class));
        assertThat(find(client.getForObject("/api/analyses", JsonNode.class), firstId)).isNull();
    }

    @Test
    void returnsSuccessfulFindingsWhenAnEngineFailsOverHttp() {
        doReturn(true).when(compiler).isImplemented();
        doThrow(new IllegalStateException("internal path C:/secret")).when(compiler).analyze(anyString(), anyString());
        doReturn(true).when(logic).isImplemented();
        doReturn(List.of(defect("Unused variable", DefectType.VARIABLE_DATA, Severity.LOW, 1, "x is never read.")))
                .when(logic).analyze(anyString(), anyString());

        JsonNode report = analyze("Failing.java", "class Failing {}");

        assertThat(report.path("status").asText()).isEqualTo("PARTIAL");
        assertThat(report.path("totalDefects").asInt()).isEqualTo(1);
        JsonNode compilerResult = report.path("engineResults").get(0);
        assertThat(compilerResult.path("status").asText()).isEqualTo("FAILED");
        assertThat(report.toString()).doesNotContain("C:/secret", "IllegalStateException", "at com.");
    }

    @Test
    void rejectsInvalidIdentifiers() {
        var badId = client.getForEntity("/api/analyses/not-a-uuid", JsonNode.class);
        assertThat(badId.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badId.getBody().path("message").asText()).contains("valid analysis identifiers");

        var missingParam = client.getForEntity("/api/analyses/compare?baseId=" + UUID.randomUUID(), JsonNode.class);
        assertThat(missingParam.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        assertNotFound(client.getForEntity("/api/analyses/" + UUID.randomUUID(), JsonNode.class));
    }

    @Test
    void rendersDemoReportsAsLabelledPdfs() {
        String demo = """
                {"fileName":"OrderTotal.java","totalDefects":1,
                 "severityCounts":{"HIGH":1,"MEDIUM":0,"LOW":0},
                 "categoryCounts":{"SYNTAX":0,"VARIABLE_DATA":0,"LOGIC":1,"MAINTAINABILITY":0},
                 "defects":[{"id":"6f1c2b9e-0c55-4b8e-9d55-2f3c4b5a6d70","name":"Negative quantity accepted",
                   "category":"LOGIC","severity":"HIGH","fileName":"OrderTotal.java","lineNumber":5,
                   "columnNumber":13,"description":"A negative quantity can produce a negative total.",
                   "suggestedSolution":"Reject negative quantities.","engine":"CUSTOM_LOGIC"}],
                 "executionTimeMs":null,"origin":"demo","sourceCode":"ignored"}
                """;
        ResponseEntity<byte[]> pdf = client.postForEntity("/api/reports/demo.pdf", json(demo), byte[].class);
        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
        assertThat(pdf.getHeaders().getContentDisposition().getFilename()).isEqualTo("demo-OrderTotal.java-report.pdf");

        var invalid = client.postForEntity("/api/reports/demo.pdf", json("{\"defects\":[]}"), JsonNode.class);
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private JsonNode analyze(String fileName, String source) {
        var body = "{\"fileName\":\"" + fileName + "\",\"sourceCode\":\"" + source + "\"}";
        ResponseEntity<JsonNode> response = client.postForEntity("/api/analyze", json(body), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().path("analysisId").isTextual()).isTrue();
        return response.getBody();
    }

    private static HttpEntity<String> json(String body) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    private static JsonNode find(JsonNode list, UUID id) {
        for (JsonNode node : list) {
            if (node.path("id").asText().equals(id.toString())) return node;
        }
        return null;
    }

    private static void assertNotFound(ResponseEntity<JsonNode> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().path("message").asText()).contains("not found");
    }
}
