package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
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
            assertThat(engine.path("implemented").asBoolean()).isFalse();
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

    private org.springframework.http.ResponseEntity<com.fasterxml.jackson.databind.JsonNode> post(String json) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return client.postForEntity("/api/analyze", new HttpEntity<>(json, headers),
                com.fasterxml.jackson.databind.JsonNode.class);
    }
}
