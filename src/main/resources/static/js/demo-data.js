export const sampleFileName = "OrderTotal.java";

export const sampleSource = [
    "public class OrderTotal {",
    "    public static double total(double price, int quantity) {",
    "        int unusedLimit = 100;",
    "        if (quantity < 0) {",
    "            return price * quantity;",
    "        }",
    "        return price * quantity",
    "    }",
    "}"
].join("\n");

export const demoReport = {
    fileName: sampleFileName,
    totalDefects: 3,
    severityCounts: { HIGH: 1, MEDIUM: 1, LOW: 1 },
    categoryCounts: { SYNTAX: 1, VARIABLE_DATA: 1, LOGIC: 1, MAINTAINABILITY: 0 },
    executionTimeMs: null,
    status: "COMPLETE",
    analysisId: null,
    analyzedAt: null,
    engineResults: [
        { engine: "JAVA_COMPILER", name: "Java Compiler Engine", status: "SUCCESS", durationMs: null, findings: 1, message: "1 finding." },
        { engine: "CUSTOM_LOGIC", name: "Custom Logic Engine", status: "SUCCESS", durationMs: null, findings: 2, message: "2 findings." },
        { engine: "PMD_CPD", name: "PMD & CPD Engine", status: "SUCCESS", durationMs: null, findings: 1, message: "1 finding." }
    ],
    metrics: {
        totalTimeMs: null, rawFindings: 4, duplicatesRemoved: 1, reportedFindings: 3,
        succeededEngines: 3, partialEngines: 0, failedEngines: 0, skippedEngines: 0
    },
    quality: {
        score: 85,
        penalty: 15,
        formula: "score = max(0, 100 - (10 x HIGH + 4 x MEDIUM + 1 x LOW))",
        breakdown: [
            { severity: "HIGH", count: 1, weight: 10, points: 10 },
            { severity: "MEDIUM", count: 1, weight: 4, points: 4 },
            { severity: "LOW", count: 1, weight: 1, points: 1 }
        ],
        basis: "Based on findings from all 3 detection engines.",
        disclaimer: "A relative indicator based only on the findings of this tool's detection engines. It is not an absolute or universal measure of code quality."
    },
    defects: [
        {
            id: "0b8f6a52-1c3e-4d7a-9e21-5a4f3c2b1d01", name: "Unused local variable", category: "VARIABLE_DATA",
            severity: "LOW", fileName: sampleFileName, lineNumber: 3, columnNumber: 13, engine: "CUSTOM_LOGIC",
            detectedBy: ["CUSTOM_LOGIC", "PMD_CPD"],
            description: "The local variable unusedLimit is assigned but never read.",
            suggestedSolution: "Remove the declaration or use the limit in quantity validation."
        },
        {
            id: "0b8f6a52-1c3e-4d7a-9e21-5a4f3c2b1d02", name: "Negative quantity accepted", category: "LOGIC",
            severity: "HIGH", fileName: sampleFileName, lineNumber: 5, columnNumber: 13, engine: "CUSTOM_LOGIC",
            detectedBy: ["CUSTOM_LOGIC"],
            description: "A negative quantity can produce a negative order total.",
            suggestedSolution: "Reject negative quantities before calculating the total."
        },
        {
            id: "0b8f6a52-1c3e-4d7a-9e21-5a4f3c2b1d03", name: "Missing semicolon", category: "SYNTAX",
            severity: "MEDIUM", fileName: sampleFileName, lineNumber: 7, columnNumber: null, engine: "JAVA_COMPILER",
            detectedBy: ["JAVA_COMPILER"],
            description: "The last return statement is missing its terminating semicolon.",
            suggestedSolution: "Add a semicolon after the return expression."
        }
    ]
};

export const demoEngineNames = {
    JAVA_COMPILER: "Java Compiler Engine",
    CUSTOM_LOGIC: "Custom Logic Engine",
    PMD_CPD: "PMD & CPD Engine"
};
