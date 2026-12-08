package com.codequality.checker.service.history;

import java.util.UUID;

/** The requested analysis does not exist, or was deleted or removed by retention. */
public class AnalysisNotFoundException extends RuntimeException {
    private final UUID id;

    public AnalysisNotFoundException(UUID id) {
        super("Analysis " + id + " was not found.");
        this.id = id;
    }

    public UUID id() {
        return id;
    }
}
