package com.codequality.checker.dto;

import com.codequality.checker.model.DetectionEngine;

public record EngineStatus(DetectionEngine id, String name, String owner,
                           String purpose, boolean implemented) {
}
