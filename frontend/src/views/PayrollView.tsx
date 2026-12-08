import { useEffect, useMemo, useState } from "react";
import type { Api, PayrollRun, Payslip } from "../api";
import { isAbort } from "../api";
import ErrorBox from "../ErrorBox";
import { currentMonth, formatDateTime, formatMoney, formatPeriod } from "../format";
import { getParam, setParams } from "../url";

const PERIOD = /^\d{4}-\d{2}$/;
// big tenants have about 1000 payslips, drawing them all at once makes the page sluggish
const PAGE = 200;

export default function PayrollView({ api }: { api: Api }) {
  const [period, setPeriod] = useState(() => {
    const p = getParam("period");
    return p && PERIOD.test(p) ? p : currentMonth();
  });
  // null until the first load comes back
  const [runs, setRuns] = useState<PayrollRun[] | null>(null);
  const [selected, setSelected] = useState<PayrollRun | null>(null);
  const [running, setRunning] = useState(false);
  const [note, setNote] = useState<{ kind: "new" | "existing"; text: string } | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    const ctrl = new AbortController();
    api
      .runs(ctrl.signal)
      .then((r) => {
        setRuns(r);
        // the run in the link if there is one, otherwise the newest
        const wanted = Number(getParam("run"));
        setSelected((cur) => cur ?? r.find((x) => x.id === wanted) ?? r[0] ?? null);
      })
      .catch((e) => {
        if (!isAbort(e)) setError(e);
      });
    return () => ctrl.abort();
  }, [api, reload]);

  useEffect(() => {
    setParams({ run: selected?.id ?? null });
  }, [selected]);

  useEffect(() => {
    if (PERIOD.test(period)) setParams({ period: period === currentMonth() ? null : period });
  }, [period]);

  async function runPayroll() {
    setRunning(true);
    setError(null);
    setNote(null);
    try {
      const { status, data } = await api.runPayroll(period);
      if (status === 201) {
        setNote({ kind: "new", text: `Ran payroll for ${formatPeriod(data.period)}: ${data.employeeCount} employees paid.` });
      } else {
        setNote({ kind: "existing", text: `${formatPeriod(data.period)} already ran, showing the existing run.` });
      }
      setSelected(data);
      setReload((n) => n + 1);
    } catch (e) {
      setError(e);
    } finally {
      setRunning(false);
    }
  }

  return (
    <>
      <div className="panel">
        <h3>Run payroll</h3>
        <div className="row">
          <label className="field">
            Period
            <input
              type="month"
              name="period"
              autoComplete="off"
              value={period}
              onChange={(e) => setPeriod(e.target.value)}
            />
          </label>
          <button type="button" onClick={runPayroll} disabled={running || !period} style={{ alignSelf: "flex-end" }}>
            {running ? "Running…" : "Run payroll"}
          </button>
        </div>
        <div role="status">
          {note && <div className={note.kind === "new" ? "success" : "note"}>{note.text}</div>}
        </div>
        <ErrorBox error={error} />
      </div>

      <div className="panel">
        <h3>Past runs</h3>
        {runs === null ? (
          // the error box above already says why, so don't leave a loading line hanging
          error ? <p className="muted">Couldn't load runs.</p> : <p className="muted">Loading runs…</p>
        ) : runs.length === 0 ? (
          <p className="muted">No payroll runs yet for this tenant.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Period</th>
                <th>Status</th>
                <th className="num">Employees</th>
                <th className="num">Total gross</th>
                <th>Completed</th>
                <th>Run id</th>
              </tr>
            </thead>
            <tbody>
              {runs.map((r) => (
                <tr
                  key={r.id}
                  className={r.id === selected?.id ? "clickable selected" : "clickable"}
                  // the row click is a mouse shortcut, the button in the first cell is the real control
                  onClick={() => setSelected(r)}
                >
                  <td>
                    <button
                      type="button"
                      className="link-button"
                      aria-pressed={r.id === selected?.id}
                      onClick={(e) => {
                        e.stopPropagation();
                        setSelected(r);
                      }}
                    >
                      {formatPeriod(r.period)}
                    </button>
                  </td>
                  <td>
                    <span className={r.status === "COMPLETED" ? "badge ok" : "badge"}>{r.status}</span>
                  </td>
                  <td className="num">{r.employeeCount}</td>
                  <td className="num">{formatMoney(r.totalGross)}</td>
                  <td>{formatDateTime(r.completedAt)}</td>
                  <td className="muted">#{r.id}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      {selected && <Payslips key={selected.id} api={api} run={selected} />}
    </>
  );
}

function Payslips({ api, run }: { api: Api; run: PayrollRun }) {
  const [slips, setSlips] = useState<Payslip[] | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [filter, setFilter] = useState("");
  const [limit, setLimit] = useState(PAGE);

  useEffect(() => {
    const ctrl = new AbortController();
    api
      .payslips(run.id, ctrl.signal)
      .then(setSlips)
      .catch((e) => {
        if (!isAbort(e)) setError(e);
      });
    return () => ctrl.abort();
  }, [api, run.id]);

  const shown = useMemo(() => {
    if (!slips) return [];
    const f = filter.trim().toLowerCase();
    if (!f) return slips;
    return slips.filter((s) =>
      `${s.firstName} ${s.lastName} ${s.employeeNumber}`.toLowerCase().includes(f),
    );
  }, [slips, filter]);

  // add up in cents so floats don't drift
  const totalGross = shown.reduce((sum, s) => sum + Math.round(Number(s.grossPay) * 100), 0) / 100;
  const prorated = shown.filter(isProrated).length;

  return (
    <div className="panel">
      <div className="row" style={{ justifyContent: "space-between" }}>
        <h3 style={{ margin: 0 }}>Payslips for {formatPeriod(run.period)}</h3>
        <input
          type="search"
          name="payslip-filter"
          aria-label="Filter payslips by name or employee number"
          autoComplete="off"
          spellCheck={false}
          placeholder="Name or AC-0001…"
          value={filter}
          onChange={(e) => {
            setFilter(e.target.value);
            setLimit(PAGE);
          }}
        />
      </div>
      <div className="summary-strip">
        <div>
          <span>Employees paid</span>
          <span>{run.employeeCount}</span>
        </div>
        <div>
          <span>Total gross (run)</span>
          <span>{formatMoney(run.totalGross)}</span>
        </div>
        <div>
          <span>Average gross</span>
          <span>{run.employeeCount ? formatMoney(Number(run.totalGross) / run.employeeCount) : "-"}</span>
        </div>
        <div>
          <span>Prorated slips</span>
          <span>{slips ? prorated : "-"}</span>
        </div>
      </div>
      <ErrorBox error={error} />
      {!slips && !error && <p className="muted">Loading payslips…</p>}
      {slips && (
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th>Employee #</th>
                <th>Name</th>
                <th className="num">Days paid</th>
                <th className="num">Gross pay</th>
              </tr>
            </thead>
            <tbody>
              {shown.slice(0, limit).map((s) => (
                <tr key={s.id}>
                  <td>{s.employeeNumber}</td>
                  <td>
                    {s.firstName} {s.lastName}
                  </td>
                  <td className="num">
                    {s.daysPaid}
                    {isProrated(s) && <span className="badge" style={{ marginLeft: 6 }}>partial</span>}
                  </td>
                  <td className="num">{formatMoney(s.grossPay)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <td colSpan={2}>
                  {filter ? `${shown.length} of ${slips.length} match` : `${slips.length} payslips`}
                  {shown.length > limit && (
                    <>
                      {" "}
                      <button type="button" className="link-button" onClick={() => setLimit((n) => n + PAGE)}>
                        Show {Math.min(PAGE, shown.length - limit)} more
                      </button>
                    </>
                  )}
                </td>
                <td />
                <td className="num">{formatMoney(totalGross)}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      )}
    </div>
  );
}

// a slip is partial when it covers fewer days than the month has
function isProrated(s: Payslip): boolean {
  const [y, m] = s.period.split("-").map(Number);
  const daysInMonth = new Date(Date.UTC(y, m, 0)).getUTCDate();
  return s.daysPaid < daysInMonth;
}
