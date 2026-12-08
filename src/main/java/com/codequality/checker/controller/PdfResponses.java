package com.codequality.checker.controller;

import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

final class PdfResponses {
    private PdfResponses() {
    }

    static ResponseEntity<byte[]> attachment(byte[] pdf, String analyzedFileName) {
        String name = analyzedFileName.replaceAll("[^A-Za-z0-9._-]", "_") + "-report.pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .body(pdf);
    }
}
