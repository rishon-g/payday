// page state lives in the hash, like #payroll?tenant=1&run=5, so a link opens the same view.
// replaceState doesn't fire hashchange, so writing here never loops back into the app

export function readHash(): { tab: string; params: URLSearchParams } {
  const raw = window.location.hash.replace(/^#/, "");
  const q = raw.indexOf("?");
  const tab = q === -1 ? raw : raw.slice(0, q);
  return { tab, params: new URLSearchParams(q === -1 ? "" : raw.slice(q + 1)) };
}

export function getParam(name: string): string | null {
  return readHash().params.get(name);
}

// null or empty removes the key
export function setParams(updates: Record<string, string | number | null | undefined>) {
  const { tab, params } = readHash();
  for (const [k, v] of Object.entries(updates)) {
    if (v === null || v === undefined || v === "") params.delete(k);
    else params.set(k, String(v));
  }
  const q = params.toString();
  window.history.replaceState(null, "", `#${tab || "timeline"}${q ? `?${q}` : ""}`);
}

export function hashFor(tab: string, params: Record<string, string | number>) {
  const q = new URLSearchParams(Object.entries(params).map(([k, v]) => [k, String(v)])).toString();
  return `#${tab}${q ? `?${q}` : ""}`;
}
