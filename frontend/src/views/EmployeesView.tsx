import { useCallback, useEffect, useState } from "react";
import type { Api, EmployeeSummary, EmployeeView, PtoBalance, Version } from "../api";
import { isAbort } from "../api";
import ErrorBox from "../ErrorBox";
import { fromDay, toDay } from "../dates";
import { formatDate, formatMoney, fullName, todayIso } from "../format";
import { getParam, setParams } from "../url";
import ChangeForm from "./ChangeForm";
import Timeline, { activeVersion, timelineRange } from "./Timeline";

const FINE_POINTER = window.matchMedia("(pointer: fine)").matches;

const ISO_DAY = /^\d{4}-\d{2}-\d{2}$/;

export default function EmployeesView({ api }: { api: Api }) {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<EmployeeSummary[]>([]);
  const [searching, setSearching] = useState(false);
  const [searchError, setSearchError] = useState<unknown>(null);
  const [selectedId, setSelectedId] = useState<number | null>(() => {
    const id = Number(getParam("emp"));
    return Number.isInteger(id) && id > 0 ? id : null;
  });

  // a new person starts on today, so drop the old as of date from the link
  const select = useCallback((id: number) => {
    setParams({ emp: id, asOf: null });
    setSelectedId(id);
  }, []);

  // wait a bit after typing so we don't fire a request on every key
  useEffect(() => {
    const ctrl = new AbortController();
    const t = setTimeout(() => {
      setSearching(true);
      api
        .searchEmployees(query.trim(), ctrl.signal)
        .then((r) => {
          setResults(r);
          setSearchError(null);
        })
        .catch((e) => {
          if (!isAbort(e)) setSearchError(e);
        })
        .finally(() => setSearching(false));
    }, 250);
    return () => {
      clearTimeout(t);
      ctrl.abort();
    };
  }, [api, query]);

  return (
    <div className="timeline-layout">
      <aside className="panel">
        <h3>Find an employee</h3>
        <input
          type="search"
          name="employee-search"
          aria-label="Find an employee"
          autoComplete="off"
          spellCheck={false}
          placeholder="Maya Patel or AC-0001…"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          style={{ width: "100%" }}
          // only grab focus with a mouse, on a phone it pops the keyboard over the page
          autoFocus={FINE_POINTER}
        />
        <ErrorBox error={searchError} />
        <ul className="search-results">
          {results.map((e) => (
            <li key={e.id}>
              <button
                type="button"
                className={e.id === selectedId ? "active" : ""}
                aria-pressed={e.id === selectedId}
                onClick={() => select(e.id)}
              >
                <span>{fullName(e)}</span>
                <small>
                  {e.employeeNumber} · {e.email}
                </small>
              </button>
            </li>
          ))}
          {!searching && results.length === 0 && !searchError && <li className="muted">No matches.</li>}
        </ul>
      </aside>

      <section>
        {selectedId === null ? (
          <div className="panel muted">Pick someone on the left to see their history.</div>
        ) : (
          <EmployeeDetail key={selectedId} api={api} id={selectedId} onSelect={select} />
        )}
      </section>
    </div>
  );
}

function EmployeeDetail({ api, id, onSelect }: { api: Api; id: number; onSelect: (id: number) => void }) {
  const today = todayIso();
  const [asOf, setAsOf] = useState(() => {
    const fromUrl = getParam("asOf");
    return fromUrl && ISO_DAY.test(fromUrl) ? fromUrl : today;
  });

  // today is the default so it stays out of the link
  useEffect(() => {
    if (ISO_DAY.test(asOf)) setParams({ asOf: asOf === today ? null : asOf });
  }, [asOf, today]);
  const [history, setHistory] = useState<Version[]>([]);
  const [reports, setReports] = useState<EmployeeSummary[]>([]);
  const [view, setView] = useState<EmployeeView | null>(null);
  const [pto, setPto] = useState<PtoBalance | null>(null);
  const [error, setError] = useState<unknown>(null);
  // bumped after a change is saved so everything reloads
  const [version, setVersion] = useState(0);

  // history and reports don't depend on the date
  useEffect(() => {
    const ctrl = new AbortController();
    Promise.all([api.history(id, ctrl.signal), api.reports(id, ctrl.signal)])
      .then(([h, r]) => {
        setHistory(h);
        setReports(r);
      })
      .catch((e) => {
        if (!isAbort(e)) setError(e);
      });
    return () => ctrl.abort();
  }, [api, id, version]);

  // the as-of view and pto balance follow the date picker
  useEffect(() => {
    if (!ISO_DAY.test(asOf)) return;
    const ctrl = new AbortController();
    const t = setTimeout(() => {
      Promise.all([api.employee(id, asOf, ctrl.signal), api.pto(id, asOf, ctrl.signal)])
        .then(([v, p]) => {
          setView(v);
          setPto(p);
          setError(null);
        })
        .catch((e) => {
          if (!isAbort(e)) setError(e);
        });
    }, 120);
    return () => {
      clearTimeout(t);
      ctrl.abort();
    };
  }, [api, id, asOf, version]);

  const onSaved = useCallback((saved: EmployeeView) => {
    setAsOf(saved.asOf ?? saved.validFrom ?? today);
    setVersion((n) => n + 1);
  }, [today]);

  const validDate = ISO_DAY.test(asOf);
  const range = timelineRange(history, validDate ? asOf : today, today);
  const active = validDate ? activeVersion(history, asOf) : undefined;

  if (!view) {
    return (
      <div className="panel">
        {error ? <ErrorBox error={error} /> : <span className="muted">Loading…</span>}
      </div>
    );
  }

  return (
    <>
      <div className="panel">
        <div className="emp-header">
          <div>
            <h2>{fullName(view)}</h2>
            <div className="muted">
              {view.employeeNumber} · {view.email} · hired {formatDate(view.hireDate)}
            </div>
          </div>
          {view.managerId && (
            <button type="button" className="secondary" onClick={() => onSelect(view.managerId!)}>
              Go to manager
            </button>
          )}
        </div>
      </div>

      <div className="panel">
        <h3>Job history</h3>
        {history.length === 0 ? (
          <p className="muted">No versions on file.</p>
        ) : (
          <Timeline versions={history} asOf={validDate ? asOf : today} today={today} onPick={setAsOf} />
        )}
        <div className="asof-controls">
          <label className="field">
            As of
            <input type="date" value={asOf} onChange={(e) => setAsOf(e.target.value)} />
          </label>
          <input
            type="range"
            aria-label="Slide the as of date"
            min={range.start}
            max={range.end}
            value={validDate ? toDay(asOf) : toDay(today)}
            onChange={(e) => setAsOf(fromDay(Number(e.target.value)))}
          />
          <button type="button" className="secondary" onClick={() => setAsOf(today)}>
            Today
          </button>
        </div>
        <ErrorBox error={error} />
      </div>

      <div className="cards">
        <div className="panel">
          <h3>Role as of {formatDate(view.asOf)}</h3>
          {view.title === null ? (
            <p className="muted">Not employed yet on this date (hired {formatDate(view.hireDate)}).</p>
          ) : (
            <dl className="kv">
              <dt>Title</dt>
              <dd>{view.title}</dd>
              <dt>Department</dt>
              <dd>{view.department}</dd>
              <dt>Salary</dt>
              <dd>{formatMoney(view.annualSalary)}</dd>
              <dt>Valid</dt>
              <dd>
                {formatDate(view.validFrom)} to {formatDate(view.validTo)}
              </dd>
              {active && (
                <>
                  <dt>Version</dt>
                  <dd>
                    {history.indexOf(active) + 1} of {history.length}
                  </dd>
                </>
              )}
            </dl>
          )}
        </div>

        <div className="panel">
          <h3>PTO balance as of {formatDate(pto?.asOf ?? asOf)}</h3>
          {pto ? (
            <>
              <div className="big-number">{Number(pto.balance).toFixed(2)} days</div>
              <dl className="kv">
                <dt>Accrued</dt>
                <dd className="num">{Number(pto.accrued).toFixed(2)}</dd>
                <dt>Used</dt>
                <dd className="num">{Number(pto.used).toFixed(2)}</dd>
                <dt>Adjusted</dt>
                <dd className="num">{Number(pto.adjusted).toFixed(2)}</dd>
              </dl>
            </>
          ) : (
            <span className="muted">-</span>
          )}
        </div>

        <div className="panel">
          <h3>Direct reports ({reports.length})</h3>
          {reports.length === 0 ? (
            <p className="muted">Nobody reports to {view.firstName}.</p>
          ) : (
            <ul className="search-results" style={{ maxHeight: 220 }}>
              {reports.map((r) => (
                <li key={r.id}>
                  <button type="button" onClick={() => onSelect(r.id)}>
                    <span>{fullName(r)}</span>
                    <small>{r.employeeNumber}</small>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      <ChangeForm api={api} employeeId={id} current={view} onSaved={onSaved} />
    </>
  );
}
