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

async function failure(response, fallback) {
    const error = await response.json().catch(() => ({}));
    return new Error(error.message || fallback);
}

export async function fetchHistory() {
    const response = await fetch("/api/history", { headers: { Accept: "application/json" } });
    if (!response.ok) throw await failure(response, "The analysis history is unavailable.");
    return response.json();
}

export async function fetchHistoryEntry(id) {
    const response = await fetch("/api/history/" + encodeURIComponent(id), { headers: { Accept: "application/json" } });
    if (!response.ok) throw await failure(response, "This analysis could not be loaded.");
    return response.json();
}

export async function clearHistory() {
    const response = await fetch("/api/history", { method: "DELETE" });
    if (!response.ok) throw await failure(response, "The history could not be cleared.");
}

export async function compareAnalyses(baseId, targetId) {
    const query = new URLSearchParams({ baseId, targetId });
    const response = await fetch("/api/history/compare?" + query, { headers: { Accept: "application/json" } });
    if (!response.ok) throw await failure(response, "These analyses could not be compared.");
    return response.json();
}

export async function fetchPdfReport(id) {
    const response = await fetch("/api/history/" + encodeURIComponent(id) + "/report.pdf",
        { headers: { Accept: "application/pdf" } });
    if (!response.ok) throw await failure(response, "The PDF report could not be created.");
    return response.blob();
}
