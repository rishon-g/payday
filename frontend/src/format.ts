// formatting helpers shared by the views

const money = new Intl.NumberFormat("en-US", { style: "currency", currency: "USD" });

export function formatMoney(n: number | string | null | undefined): string {
  if (n === null || n === undefined || n === "") return "-";
  return money.format(Number(n));
}

export const OPEN_END = "9999-12-31";

// dates come in as yyyy-mm-dd with no time, so format them in utc or they can slip a day
const dateFmt = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeZone: "UTC" });
const monthFmt = new Intl.DateTimeFormat("en-US", { month: "long", year: "numeric", timeZone: "UTC" });

export function formatDate(d: string | null | undefined): string {
  if (!d) return "-";
  if (d === OPEN_END) return "present";
  const [y, m, day] = d.split("-").map(Number);
  if (!y || !m || !day) return d;
  return dateFmt.format(new Date(Date.UTC(y, m - 1, day)));
}

// "2026-06" -> "June 2026"
export function formatPeriod(p: string | null | undefined): string {
  if (!p) return "-";
  const [y, m] = p.split("-").map(Number);
  if (!y || !m) return p;
  return monthFmt.format(new Date(Date.UTC(y, m - 1, 1)));
}

export function todayIso(): string {
  // local date, toISOString would give utc and can be off by a day
  const now = new Date();
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const day = String(now.getDate()).padStart(2, "0");
  return `${now.getFullYear()}-${m}-${day}`;
}

export function currentMonth(): string {
  return todayIso().slice(0, 7);
}

const dateTimeFmt = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeStyle: "short" });

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "-";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return dateTimeFmt.format(d);
}

export function fullName(e: { firstName: string; lastName: string }): string {
  return `${e.firstName} ${e.lastName}`;
}
