package com.codequality.checker.service;

import java.util.UUID;

/** No saved analysis has the requested ID: it never existed, was evicted, was cleared or the server restarted. */
public class AnalysisNotFoundException extends RuntimeException {
    public AnalysisNotFoundException(UUID id) {
        super("No saved analysis has ID " + id + ".");
    }
}
