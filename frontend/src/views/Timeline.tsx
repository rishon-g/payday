import { useMemo } from "react";
import type { Version } from "../api";
import { fromDay, toDay } from "../dates";
import { OPEN_END, formatDate, formatMoney } from "../format";

interface Props {
  versions: Version[];
  asOf: string;
  today: string;
  onPick: (date: string) => void;
}

// works out the visible date range. open ended versions get drawn up to a bit past today
export function timelineRange(versions: Version[], asOf: string, today: string) {
  if (versions.length === 0) {
    const t = toDay(today);
    return { start: t - 365, end: t + 365 };
  }
  const first = toDay(versions[0].validFrom);
  let last = toDay(today);
  for (const v of versions) {
    last = Math.max(last, toDay(v.validFrom));
    if (v.validTo !== OPEN_END) last = Math.max(last, toDay(v.validTo));
  }
  last = Math.max(last, toDay(asOf));
  // a little room on both sides so you can slide to before hire
  return { start: first - 180, end: last + 365 };
}

export function activeVersion(versions: Version[], asOf: string): Version | undefined {
  // validTo is exclusive, the next version starts on that day
  return versions.find((v) => v.validFrom <= asOf && asOf < v.validTo);
}

export default function Timeline({ versions, asOf, today, onPick }: Props) {
  const { start, end } = useMemo(() => timelineRange(versions, asOf, today), [versions, asOf, today]);
  const span = end - start;
  const pct = (day: number) => ((Math.min(Math.max(day, start), end) - start) / span) * 100;

  const active = activeVersion(versions, asOf);

  // one tick per jan 1st, thinned out if the range is long
  const ticks = useMemo(() => {
    const out: { label: string; left: number }[] = [];
    const y0 = Number(fromDay(start).slice(0, 4)) + 1;
    const y1 = Number(fromDay(end).slice(0, 4));
    const step = Math.max(1, Math.ceil((y1 - y0 + 1) / 12));
    for (let y = y0; y <= y1; y += step) {
      const d = toDay(`${y}-01-01`);
      out.push({ label: String(y), left: ((d - start) / span) * 100 });
    }
    return out;
  }, [start, end, span]);

  return (
    <div className="timeline">
      <div className="timeline-track">
        {versions.map((v) => {
          const from = toDay(v.validFrom);
          const to = v.validTo === OPEN_END ? end : toDay(v.validTo);
          const left = pct(from);
          const width = pct(to) - left;
          const isActive = active?.id === v.id;
          // the tooltip is mouse only, so the same details go in the label for keyboard and screen readers
          const details = `${v.title}, ${v.department}, ${formatMoney(v.annualSalary)}, ${formatDate(v.validFrom)} to ${formatDate(v.validTo)}`;
          return (
            <button
              key={v.id}
              type="button"
              className={isActive ? "segment active" : "segment"}
              style={{ left: `${left}%`, width: `${width}%` }}
              title={details}
              aria-label={details}
              aria-pressed={isActive}
              onClick={() => onPick(v.validFrom)}
            >
              <span>{v.title}</span>
              <small>{formatMoney(v.annualSalary)}</small>
            </button>
          );
        })}
      </div>
      <div className="asof-marker" aria-hidden="true" style={{ left: `${pct(toDay(asOf))}%` }} />
      <div className="timeline-axis" aria-hidden="true">
        {ticks.map((t) => (
          <span key={t.label} style={{ left: `${t.left}%` }}>
            {t.label}
          </span>
        ))}
      </div>
    </div>
  );
}
