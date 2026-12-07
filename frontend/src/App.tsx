import { useEffect, useMemo, useState } from "react";
import { makeApi } from "./api";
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
  const h = window.location.hash.replace("#", "");
  return TABS.some((t) => t.id === h) ? (h as Tab) : "timeline";
}

function readTenant(): number {
  const saved = Number(localStorage.getItem("payday.tenant"));
  return TENANT_IDS.includes(saved) ? saved : 1;
}

export default function App() {
  const [tenantId, setTenantId] = useState(readTenant);
  const [tab, setTab] = useState<Tab>(readTab);

  // keep the tab in the url hash so refresh and back button work
  useEffect(() => {
    const onHash = () => setTab(readTab());
    window.addEventListener("hashchange", onHash);
    return () => window.removeEventListener("hashchange", onHash);
  }, []);

  useEffect(() => {
    localStorage.setItem("payday.tenant", String(tenantId));
  }, [tenantId]);

  const api = useMemo(() => makeApi(tenantId), [tenantId]);

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="logo">$</span>
          PayDay <span className="muted">admin</span>
        </div>
        <nav className="tabs">
          {TABS.map((t) => (
            <a key={t.id} href={`#${t.id}`} className={t.id === tab ? "tab active" : "tab"}>
              {t.label}
            </a>
          ))}
        </nav>
        <label className="tenant-picker">
          Tenant
          <select value={tenantId} onChange={(e) => setTenantId(Number(e.target.value))}>
            {TENANT_IDS.map((id) => (
              <option key={id} value={id}>
                {tenantLabel(id)}
              </option>
            ))}
          </select>
        </label>
      </header>

      {/* key on the tenant so every view starts fresh when it changes */}
      <main className="content" key={tenantId}>
        {tab === "timeline" && <EmployeesView api={api} />}
        {tab === "payroll" && <PayrollView api={api} />}
        {tab === "ask" && <AskHrView api={api} />}
      </main>
    </div>
  );
}
