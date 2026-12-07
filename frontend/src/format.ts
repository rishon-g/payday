// formatting helpers shared by the views

const money = new Intl.NumberFormat("en-US", { style: "currency", currency: "USD" });

export function formatMoney(n: number | string | null | undefined): string {
  if (n === null || n === undefined || n === "") return "-";
  return money.format(Number(n));
}

export const OPEN_END = "9999-12-31";

export function formatDate(d: string | null | undefined): string {
  if (!d) return "-";
  if (d === OPEN_END) return "present";
  return d;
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

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "-";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString();
}

export function fullName(e: { firstName: string; lastName: string }): string {
  return `${e.firstName} ${e.lastName}`;
}
