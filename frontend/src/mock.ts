// fake api for trying ui changes without mysql and the backend running.
// turned on with npm run dev:mock, never used in a normal build.
// the people match the planted ones in the seeder so screenshots look like the real thing
import type { Api, EmployeeSummary, EmployeeView, PayrollRun, Payslip, Version } from "./api";
import { ApiError } from "./api";

const FIRST = ["Lena", "Marcus", "Sofia", "Daniel", "Aisha", "Ethan", "Noor", "Lucas", "Hana", "Mateo", "Zara", "Owen", "Ines", "Kofi", "Ruth", "Theo", "Yara", "Felix", "Mina", "Ravi"];
const LAST = ["Okafor", "Lindqvist", "Moreau", "Tanaka", "Silva", "Brennan", "Haddad", "Novak", "Castillo", "Mensah", "Ortiz", "Kowalski", "Rahman", "Fischer", "Duarte", "Nguyen", "Abbott", "Varga", "Sato", "Quinn"];
const TITLES: [string, string, number][] = [
  ["Software Engineer II", "Engineering", 132000],
  ["Senior Software Engineer", "Engineering", 168000],
  ["Product Designer", "Design", 121000],
  ["Financial Analyst", "Finance", 94000],
  ["Account Executive", "Sales", 88000],
  ["HR Business Partner", "People", 99000],
  ["Support Specialist", "Support", 64000],
];

interface Person extends EmployeeSummary {
  hireDate: string;
  versions: Version[];
}

let vid = 1;
const v = (title: string, department: string, annualSalary: number, validFrom: string, validTo = "9999-12-31"): Version => ({
  id: vid++,
  title,
  department,
  annualSalary,
  validFrom,
  validTo,
});

const people: Person[] = [
  {
    id: 1, employeeNumber: "AC-0001", firstName: "Maya", lastName: "Patel", email: "maya.patel@acme.example", managerId: null, hireDate: "2019-03-04",
    versions: [
      v("Engineering Manager", "Engineering", 165000, "2019-03-04", "2022-01-01"),
      v("Director of Engineering", "Engineering", 198000, "2022-01-01", "2026-03-01"),
      v("VP of Engineering", "Engineering", 236000, "2026-03-01"),
    ],
  },
  {
    id: 2, employeeNumber: "AC-0002", firstName: "Jordan", lastName: "Reyes", email: "jordan.reyes@acme.example", managerId: 1, hireDate: "2021-06-14",
    versions: [
      v("Software Engineer II", "Engineering", 128000, "2021-06-14", "2023-04-01"),
      v("Senior Software Engineer", "Engineering", 156000, "2023-04-01", "2026-09-01"),
      v("Engineering Manager", "Engineering", 182000, "2026-09-01"),
    ],
  },
  { id: 3, employeeNumber: "AC-0003", firstName: "Alex", lastName: "Kim", email: "alex.kim@acme.example", managerId: 2, hireDate: "2024-02-05", versions: [v("Software Engineer II", "Engineering", 134000, "2024-02-05")] },
  { id: 4, employeeNumber: "AC-0004", firstName: "Alex", lastName: "Kim", email: "alex.kim2@acme.example", managerId: 1, hireDate: "2023-08-21", versions: [v("Financial Analyst", "Finance", 96000, "2023-08-21")] },
  { id: 5, employeeNumber: "AC-0005", firstName: "Priya", lastName: "Nair", email: "priya.nair@acme.example", managerId: 2, hireDate: "2022-11-07", versions: [v("Product Designer", "Design", 118000, "2022-11-07", "2025-07-01"), v("Senior Product Designer", "Design", 141000, "2025-07-01")] },
  { id: 6, employeeNumber: "AC-0006", firstName: "Omar", lastName: "Haddad", email: "omar.haddad@acme.example", managerId: 2, hireDate: "2026-11-16", versions: [v("Software Engineer I", "Engineering", 112000, "2026-11-16")] },
];

// filler people so lists and payslip tables have some length to them
for (let i = 0; i < 40; i++) {
  const [title, department, salary] = TITLES[i % TITLES.length];
  const first = FIRST[i % FIRST.length];
  const last = LAST[(i * 7) % LAST.length];
  const hired = `${2018 + (i % 8)}-${String(1 + (i % 12)).padStart(2, "0")}-01`;
  people.push({
    id: 7 + i,
    employeeNumber: `AC-${String(7 + i).padStart(4, "0")}`,
    firstName: first,
    lastName: last,
    email: `${first}.${last}@acme.example`.toLowerCase(),
    managerId: 1 + (i % 2),
    hireDate: hired,
    versions: [v(title, department, salary + (i % 5) * 2500, hired)],
  });
}

const summary = ({ id, employeeNumber, firstName, lastName, email, managerId }: Person): EmployeeSummary => ({
  id, employeeNumber, firstName, lastName, email, managerId,
});

function find(id: number): Person {
  const p = people.find((x) => x.id === id);
  if (!p) throw new ApiError(404, { title: "Not Found", detail: `employee ${id} not found`, code: "NOT_FOUND" });
  return p;
}

function viewAsOf(p: Person, asOf: string): EmployeeView {
  const cur = p.versions.find((x) => x.validFrom <= asOf && asOf < x.validTo);
  return {
    ...summary(p),
    hireDate: p.hireDate,
    asOf,
    title: cur?.title ?? null,
    department: cur?.department ?? null,
    annualSalary: cur?.annualSalary ?? null,
    validFrom: cur?.validFrom ?? null,
    validTo: cur?.validTo ?? null,
  };
}

function monthsBetween(from: string, to: string): number {
  const [y1, m1] = from.split("-").map(Number);
  const [y2, m2] = to.split("-").map(Number);
  return Math.max(0, (y2 - y1) * 12 + (m2 - m1));
}

function makeRun(id: number, period: string): { run: PayrollRun; slips: Payslip[] } {
  const [y, m] = period.split("-").map(Number);
  const days = new Date(Date.UTC(y, m, 0)).getUTCDate();
  const slips: Payslip[] = [];
  for (const p of people) {
    const start = `${period}-01`;
    if (p.hireDate > `${period}-${days}`) continue;
    const cur = viewAsOf(p, p.hireDate > start ? p.hireDate : start);
    if (cur.annualSalary === null) continue;
    const hiredDay = p.hireDate.startsWith(period) ? Number(p.hireDate.slice(8)) : 1;
    const daysPaid = days - hiredDay + 1;
    const gross = Math.round((cur.annualSalary / 12) * (daysPaid / days) * 100) / 100;
    slips.push({ id: id * 1000 + p.id, employeeId: p.id, employeeNumber: p.employeeNumber, firstName: p.firstName, lastName: p.lastName, period, grossPay: gross, daysPaid });
  }
  const total = slips.reduce((s, x) => s + Math.round(x.grossPay * 100), 0) / 100;
  return {
    run: { id, period, status: "COMPLETED", employeeCount: slips.length, totalGross: total, startedAt: `${period}-28T14:02:00Z`, completedAt: `${period}-28T14:02:01Z`, idempotencyKey: null },
    slips,
  };
}

const runs = [makeRun(12, "2026-11"), makeRun(11, "2026-10"), makeRun(10, "2026-09")];

const wait = <T,>(value: T, ms = 120): Promise<T> => new Promise((r) => setTimeout(() => r(value), ms));

export function makeMockApi(_tenantId: number): Api {
  return {
    searchEmployees: (q: string) => {
      const f = q.trim().toLowerCase();
      const hits = people.filter((p) => !f || `${p.firstName} ${p.lastName} ${p.employeeNumber} ${p.email}`.toLowerCase().includes(f));
      return wait(hits.slice(0, 20).map(summary));
    },
    employee: (id: number, asOf: string) => wait(viewAsOf(find(id), asOf)),
    history: (id: number) => wait(find(id).versions),
    pto: (id: number, asOf: string) => {
      const p = find(id);
      const accrued = monthsBetween(p.hireDate, asOf) * 1.25;
      const used = Math.min(accrued, 6 + (id % 4) * 2);
      return wait({ employeeId: id, asOf, accrued, used, adjusted: 0, balance: accrued - used });
    },
    reports: (id: number) => wait(people.filter((p) => p.managerId === id).map(summary)),
    applyChange: (id: number, change) => {
      const p = find(id);
      const cur = viewAsOf(p, change.effectiveDate);
      const last = p.versions[p.versions.length - 1];
      last.validTo = change.effectiveDate;
      const next = v(change.title ?? cur.title ?? "", change.department ?? cur.department ?? "", change.annualSalary ?? cur.annualSalary ?? 0, change.effectiveDate);
      p.versions.push(next);
      return wait(viewAsOf(p, change.effectiveDate));
    },
    runs: () => wait(runs.map((r) => r.run)),
    runPayroll: (period: string) => {
      const existing = runs.find((r) => r.run.period === period);
      if (existing) return wait({ status: 200, data: existing.run });
      const made = makeRun(runs[0].run.id + 1, period);
      runs.unshift(made);
      return wait({ status: 201, data: made.run }, 600);
    },
    payslips: (runId: number) => wait(runs.find((r) => r.run.id === runId)?.slips ?? []),
    ask: (question: string) =>
      wait(
        {
          answer: "Maya Patel (AC-0001) was a Director of Engineering on 2026-02-01, earning $198,000 a year. She became VP of Engineering on 2026-03-01.",
          toolCalls: [
            { name: "find_employees", input: { query: "Maya Patel" }, ok: true },
            { name: "get_employee", input: { employeeId: 1, asOf: "2026-02-01" }, ok: true },
          ],
          model: `mock (asked: ${question.slice(0, 30)})`,
          iterations: 3,
          inputTokens: 2140,
          outputTokens: 61,
        },
        900,
      ),
  };
}
