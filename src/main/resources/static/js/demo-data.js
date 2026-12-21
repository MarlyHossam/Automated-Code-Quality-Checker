export const sampleFileName = "LogicSample.java";

export const sampleSource = `public class LogicSample {
    void checkOrder(int[] quantities) {
        if (false) {
            System.out.println("Checking order");
        }
        for (int item = 0; item <= quantities.length; item++) {
            System.out.println(quantities[item]);
        }
        int pricePerItem = 100 / 0;
        int remainingItems = 10 % 0;
        int total = "Hello";
        System.out.println(total);
    }
}`;

// Illustrative demo report based on expected analysis results.
export const demoReport = {
    "fileName": "LogicSample.java",
    "lineCount": 14,
    "totalDefects": 8,
    "severityCounts": {
        "HIGH": 3,
        "MEDIUM": 1,
        "LOW": 4
    },
    "categoryCounts": {
        "SYNTAX": 0,
        "VARIABLE_DATA": 3,
        "LOGIC": 4,
        "MAINTAINABILITY": 1
    },
    "defects": [
        {
            "id": "demo-1",
            "name": "Missing documentation",
            "category": "MAINTAINABILITY",
            "severity": "LOW",
            "fileName": "LogicSample.java",
            "lineNumber": 1,
            "columnNumber": 8,
            "description": "Public class LogicSample is missing Javadoc.",
            "suggestedSolution": "Add Javadoc describing the declaration's purpose and document each formal parameter and the return value where applicable.",
            "engine": "PMD_CPD"
        },
        {
            "id": "demo-2",
            "name": "Constant condition",
            "category": "LOGIC",
            "severity": "LOW",
            "fileName": "LogicSample.java",
            "lineNumber": 3,
            "columnNumber": 13,
            "description": "This if condition is always false.",
            "suggestedSolution": "Use a condition that can vary, or keep only the branch that can run.",
            "engine": "CUSTOM_LOGIC"
        },
        {
            "id": "demo-3",
            "name": "Potential array index out of bounds",
            "category": "LOGIC",
            "severity": "MEDIUM",
            "fileName": "LogicSample.java",
            "lineNumber": 6,
            "columnNumber": 28,
            "description": "The loop can index the array at its length, which is past the last valid index.",
            "suggestedSolution": "Use < instead of <= to stop before the index reaches the array length.",
            "engine": "CUSTOM_LOGIC"
        },
        {
            "id": "demo-4",
            "name": "Unused local variable",
            "category": "VARIABLE_DATA",
            "severity": "LOW",
            "fileName": "LogicSample.java",
            "lineNumber": 9,
            "columnNumber": 13,
            "description": "Avoid unused local variables such as 'pricePerItem'.",
            "suggestedSolution": "Remove the unused local variable and its assignments when safe. Preserve side effects, including automatic resource cleanup.",
            "engine": "PMD_CPD"
        },
        {
            "id": "demo-5",
            "name": "Division by zero",
            "category": "LOGIC",
            "severity": "HIGH",
            "fileName": "LogicSample.java",
            "lineNumber": 9,
            "columnNumber": 34,
            "description": "This integer division or remainder uses a zero divisor.",
            "suggestedSolution": "Replace the divisor with a nonzero value.",
            "engine": "CUSTOM_LOGIC"
        },
        {
            "id": "demo-6",
            "name": "Unused local variable",
            "category": "VARIABLE_DATA",
            "severity": "LOW",
            "fileName": "LogicSample.java",
            "lineNumber": 10,
            "columnNumber": 13,
            "description": "Avoid unused local variables such as 'remainingItems'.",
            "suggestedSolution": "Remove the unused local variable and its assignments when safe. Preserve side effects, including automatic resource cleanup.",
            "engine": "PMD_CPD"
        },
        {
            "id": "demo-7",
            "name": "Division by zero",
            "category": "LOGIC",
            "severity": "HIGH",
            "fileName": "LogicSample.java",
            "lineNumber": 10,
            "columnNumber": 35,
            "description": "This integer division or remainder uses a zero divisor.",
            "suggestedSolution": "Replace the divisor with a nonzero value.",
            "engine": "CUSTOM_LOGIC"
        },
        {
            "id": "demo-8",
            "name": "Incompatible Types",
            "category": "VARIABLE_DATA",
            "severity": "HIGH",
            "fileName": "LogicSample.java",
            "lineNumber": 11,
            "columnNumber": 21,
            "description": "incompatible types: java.lang.String cannot be converted to int",
            "suggestedSolution": "Use a value compatible with the required Java type. Review assignments, arguments or return expressions as appropriate.",
            "engine": "JAVA_COMPILER"
        }
    ],
    "duplicatesRemoved": 0,
    "qualityScore": {
        "score": 57,
        "grade": "F",
        "penalty": 43,
        "partialCoverage": false
    },
    "executionTimeMs": null,
    "engineRuns": [
        {
            "id": "JAVA_COMPILER",
            "name": "Java Compiler Engine",
            "status": "COMPLETED",
            "durationMs": null,
            "defectsFound": 1,
            "message": null
        },
        {
            "id": "CUSTOM_LOGIC",
            "name": "Custom Logic Engine",
            "status": "COMPLETED",
            "durationMs": null,
            "defectsFound": 4,
            "message": null
        },
        {
            "id": "PMD_CPD",
            "name": "PMD & CPD Engine",
            "status": "COMPLETED",
            "durationMs": null,
            "defectsFound": 3,
            "message": null
        }
    ]
};