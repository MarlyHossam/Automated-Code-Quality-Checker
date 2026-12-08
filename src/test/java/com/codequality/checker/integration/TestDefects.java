package com.codequality.checker.integration;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.UUID;

/** Builds findings the way an engine does: without engine attribution. */
final class TestDefects {
    private TestDefects() {
    }

    static Defect defect(String name, DefectType category, Severity severity, int line, String description) {
        return new Defect(UUID.randomUUID(), name, category, severity, "Main.java", line, null,
                description, "Fix it.");
    }

    static Defect attributed(Defect defect, DetectionEngine engine) {
        return defect.withEngine(engine);
    }
}
