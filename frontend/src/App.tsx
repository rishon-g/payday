import { useEffect, useMemo, useState, type MouseEvent } from "react";
import { makeApi } from "./api";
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

// hash routing means a plain #main link would switch tabs, so move focus by hand
function skipToMain(e: MouseEvent<HTMLAnchorElement>) {
  e.preventDefault();
  document.getElementById("main-content")?.focus();
}

export default function App() {
  const [tenantId, setTenantId] = useState(readTenant);
  const [tab, setTab] = useState<Tab>(readTab);

  // keep the tab in the url hash so refresh and back button work
  useEffect(() => {
    const onHash = () => {
      setTab(readTab());
      setTenantId(readTenant());
    };
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    localStorage.setItem("payday.tenant", String(tenantId));
    setParams({ tenant: tenantId });
  }, [tenantId]);

  function changeTenant(id: number) {
    // the employee or run in the link belongs to the old tenant, so drop it
    window.history.replaceState(null, "", hashFor(tab, { tenant: id }));
    setTenantId(id);
  }

  const api = useMemo(() => makeApi(tenantId), [tenantId]);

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
              href={hashFor(t.id, { tenant: tenantId })}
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
