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

async function getJson(url, options = {}) {
    const response = await fetch(url, { headers: { Accept: "application/json" }, ...options });
    if (response.status === 404) throw new Error("That analysis no longer exists. It may have been deleted.");
    if (!response.ok) {
        const error = await response.json().catch(() => ({}));
        throw new Error(error.message || "The server could not complete the request. Try again.");
    }
    return response.status === 204 ? null : response.json();
}

export const fetchHistory = () => getJson("/api/analyses");

export const fetchAnalysis = id => getJson("/api/analyses/" + encodeURIComponent(id));

export const deleteAnalysis = id => getJson("/api/analyses/" + encodeURIComponent(id), { method: "DELETE" });

export const compareAnalyses = (baseId, targetId) => getJson("/api/analyses/compare?baseId=" +
    encodeURIComponent(baseId) + "&targetId=" + encodeURIComponent(targetId));

export const pdfUrl = id => "/api/analyses/" + encodeURIComponent(id) + "/report.pdf";

export async function fetchDemoPdf(report) {
    const response = await fetch("/api/reports/demo.pdf", {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/pdf" },
        body: JSON.stringify(report)
    });
    if (!response.ok) throw new Error("The demo PDF could not be created. Try again.");
    return response.blob();
}
