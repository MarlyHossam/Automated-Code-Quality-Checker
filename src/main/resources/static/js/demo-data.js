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
    duplicatesRemoved: 0,
    // One HIGH, one MEDIUM and one LOW finding: 100 - 10 - 5 - 2.
    qualityScore: { score: 83, grade: "B", penalty: 17, partialCoverage: false },
    defects: [
        {
            id: "demo-unused", name: "Unused local variable", category: "VARIABLE_DATA",
            severity: "LOW", fileName: sampleFileName, lineNumber: 3, columnNumber: 13, engine: "PMD_CPD",
            description: "The local variable unusedLimit is assigned but never read.",
            suggestedSolution: "Remove the declaration or use the limit in quantity validation."
        },
        {
            id: "demo-quantity", name: "Negative quantity accepted", category: "LOGIC",
            severity: "HIGH", fileName: sampleFileName, lineNumber: 5, columnNumber: 13, engine: "CUSTOM_LOGIC",
            description: "A negative quantity can produce a negative order total.",
            suggestedSolution: "Reject negative quantities before calculating the total."
        },
        {
            id: "demo-semicolon", name: "Missing semicolon", category: "SYNTAX",
            severity: "MEDIUM", fileName: sampleFileName, lineNumber: 7, columnNumber: null, engine: "JAVA_COMPILER",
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
