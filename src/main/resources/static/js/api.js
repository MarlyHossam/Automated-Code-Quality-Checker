export async function fetchEngines() {
    const response = await fetch("/api/engines", { headers: { Accept: "application/json" } });
    if (!response.ok) throw new Error("Live engine status is unavailable.");
    return response.json();
}

export async function analyzeSource(fileName, sourceCode, signal) {
    const response = await fetch("/api/analyze", {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify({ fileName, sourceCode }),
        signal
    });

    if (response.status === 400) {
        const error = await response.json().catch(() => ({}));
        throw new Error(Object.values(error.fields ?? {}).join(" ") || error.message || "Check your Java file and source.");
    }
    if (!response.ok) {
        throw new Error("The analysis server could not complete the request. Try again.");
    }
    return response.json();
}
