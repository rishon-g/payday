import { useEffect, useMemo, useState, type MouseEvent } from "react";
import { makeApi, type Api } from "./api";
import { getParam, hashFor, readHash, setParams } from "./url";
import AskHrView from "./views/AskHrView";
import EmployeesView from "./views/EmployeesView";
import PayrollView from "./views/PayrollView";

const TENANT_IDS = Array.from({ length: 25 }, (_, i) => i + 1);

// there's no tenant list endpoint yet so only tenant 1 gets a real name
function tenantLabel(id: number): string {
  return id === 1 ? "1 - Acme Robotics" : `Tenant ${id}`;
}

type Tab = "timeline" | "payroll" | "ask";

const TABS: { id: Tab; label: string }[] = [
  { id: "timeline", label: "Employee timeline" },
  { id: "payroll", label: "Payroll" },
  { id: "ask", label: "Ask HR" },
];

function readTab(): Tab {
  const h = readHash().tab;
  return TABS.some((t) => t.id === h) ? (h as Tab) : "timeline";
}

// a tenant in the link wins, otherwise whatever was picked last time
function readTenant(): number {
  const fromUrl = Number(getParam("tenant"));
  if (TENANT_IDS.includes(fromUrl)) return fromUrl;
  const saved = Number(localStorage.getItem("payday.tenant"));
  return TENANT_IDS.includes(saved) ? saved : 1;
}

// design themes being tried out, picked with ?theme= in the hash or the picker in dev
// stripe won the trial run, classic is the original look and the rest stay to compare in dev
const THEMES = ["stripe", "classic", "linear", "ramp", "notion"] as const;
type Theme = (typeof THEMES)[number];
const DEFAULT_THEME: Theme = "stripe";

function readTheme(): Theme {
  const t = getParam("theme");
  return THEMES.includes(t as Theme) ? (t as Theme) : DEFAULT_THEME;
}

// hash routing means a plain #main link would switch tabs, so move focus by hand
function skipToMain(e: MouseEvent<HTMLAnchorElement>) {
  e.preventDefault();
  document.getElementById("main-content")?.focus();
}

// mockApi comes from main.tsx in `npm run dev:mock`, so the ui runs without the backend
export default function App({ mockApi }: { mockApi?: (tenantId: number) => Api }) {
  const [tenantId, setTenantId] = useState(readTenant);
  const [tab, setTab] = useState<Tab>(readTab);
  const [theme, setTheme] = useState<Theme>(readTheme);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    setParams({ theme: theme === DEFAULT_THEME ? null : theme });
  }, [theme]);

  // keep the tab in the url hash so refresh and back button work
  useEffect(() => {
    const onHash = () => {
      setTab(readTab());
      setTenantId(readTenant());
      setTheme(readTheme());
    };
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    localStorage.setItem("payday.tenant", String(tenantId));
    setParams({ tenant: tenantId });
  }, [tenantId]);

  // what every tab link keeps, the theme rides along so switching tabs doesn't lose it
  const linkParams = (id: number): Record<string, string | number> =>
    theme === DEFAULT_THEME ? { tenant: id } : { tenant: id, theme };

  function changeTenant(id: number) {
    // the employee or run in the link belongs to the old tenant, so drop it
    window.history.replaceState(null, "", hashFor(tab, linkParams(id)));
    setTenantId(id);
  }

  const api = useMemo(() => (mockApi ? mockApi(tenantId) : makeApi(tenantId)), [mockApi, tenantId]);

  return (
    <div className="app">
      <a className="skip-link" href="#main-content" onClick={skipToMain}>
        Skip to content
      </a>
      <header className="topbar">
        <h1 className="brand">
          <span className="logo" aria-hidden="true">
            $
          </span>
          PayDay <span className="muted">admin</span>
        </h1>
        <nav className="tabs" aria-label="Sections">
          {TABS.map((t) => (
            <a
              key={t.id}
              href={hashFor(t.id, linkParams(tenantId))}
              className={t.id === tab ? "tab active" : "tab"}
              aria-current={t.id === tab ? "page" : undefined}
            >
              {t.label}
            </a>
          ))}
        </nav>
        <label className="tenant-picker">
          Tenant
          <select name="tenant" value={tenantId} onChange={(e) => changeTenant(Number(e.target.value))}>
            {TENANT_IDS.map((id) => (
              <option key={id} value={id}>
                {tenantLabel(id)}
              </option>
            ))}
          </select>
        </label>
        {import.meta.env.DEV && (
          <label className="tenant-picker">
            Theme
            <select name="theme" value={theme} onChange={(e) => setTheme(e.target.value as Theme)}>
              {THEMES.map((t) => (
                <option key={t} value={t}>
                  {t}
                </option>
              ))}
            </select>
          </label>
        )}
      </header>

      {/* key on the tenant so every view starts fresh when it changes */}
      <main className="content" id="main-content" tabIndex={-1} key={tenantId}>
        {tab === "timeline" && <EmployeesView api={api} />}
        {tab === "payroll" && <PayrollView api={api} />}
        {tab === "ask" && <AskHrView api={api} />}
      </main>
    </div>
  );
}
