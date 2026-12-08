package com.codequality.checker.model;

public enum DetectionEngine {
    JAVA_COMPILER("Java Compiler Engine", "Marly",
            "Reports Java syntax and compilation diagnostics."),
    CUSTOM_LOGIC("Custom Logic Engine", "Mahmoud",
            "Checks variable handling and common logic mistakes."),
    PMD_CPD("PMD & CPD Engine", "Zyad",
            "Flags maintainability issues and duplicated code using PMD and CPD.");

    private final String name;
    private final String owner;
    private final String purpose;

    DetectionEngine(String name, String owner, String purpose) {
        this.name = name;
        this.owner = owner;
        this.purpose = purpose;
    }

    public String displayName() {
        return name;
    }

    public String owner() {
        return owner;
    }

    public String purpose() {
        return purpose;
    }
}
