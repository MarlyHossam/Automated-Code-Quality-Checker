package com.codequality.checker;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A4: a valid file name, including leading and trailing spaces, must stay exactly the same in the API response,
 * the history and the PDF report, while names with directories or control characters are still rejected.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FileNamePreservationTests {
    @Autowired
    private TestRestTemplate client;

    @ParameterizedTest
    @ValueSource(strings = {"  report.java", "report .java", "  Spaced  Name .java"})
    void keepsTheExactFileNameEverywhere(String name) throws IOException {
        var response = client.postForEntity("/api/analyze", Map.of("fileName", name, "sourceCode", "class Main {}"),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode report = response.getBody();
        String id = report.path("id").asText();
        assertThat(report.path("fileName").asText()).isEqualTo(name);

        JsonNode summary = null;
        for (JsonNode entry : client.getForObject("/api/history", JsonNode.class)) {
            if (entry.path("id").asText().equals(id)) {
                summary = entry;
            }
        }
        assertThat(summary).isNotNull();
        assertThat(summary.path("fileName").asText()).isEqualTo(name);
        JsonNode saved = client.getForObject("/api/history/" + id, JsonNode.class);
        assertThat(saved.path("report").path("fileName").asText()).isEqualTo(name);

        var pdf = client.getForEntity("/api/history/" + id + "/report.pdf", byte[].class);
        assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pdf.getHeaders().getContentDisposition().getFilename())
                .isEqualTo(name.substring(0, name.length() - ".java".length()) + "-report.pdf");
        // The text extractor may add a space at the start of a line, so check for the exact name, spaces included,
        // directly before the separator.
        assertThat(firstPageLines(pdf.getBody())[1]).contains(name + "  ·  ");
    }

    @ParameterizedTest
    @ValueSource(strings = {"  ../report.java", "  dir/report.java", "  dir\\\\report.java", "  report\\u0000.java",
            "  report\\n.java", "  report.txt"})
    void stillRejectsUnsafeNames(String escapedName) {
        var body = "{\"fileName\":\"" + escapedName + "\",\"sourceCode\":\"class Main {}\"}";
        var headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var response = client.postForEntity("/api/analyze", new org.springframework.http.HttpEntity<>(body, headers),
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().path("fields").has("fileName")).isTrue();
    }

    private static String[] firstPageLines(byte[] pdf) throws IOException {
        var reader = new PdfReader(pdf);
        try {
            return new PdfTextExtractor(reader).getTextFromPage(1).split("\\R");
        } finally {
            reader.close();
        }
    }
}
