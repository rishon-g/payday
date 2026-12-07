# PayDay design doc

## Problem

A payroll provider runs pay and paid time off (PTO) for many companies from one service. Each company is a tenant. Three things have to hold at once:

1. A tenant can never read or change another tenant's rows, even through a bug in one endpoint.
2. HR data changes over time and the old values still matter. Payroll for March has to use the salary that was in effect in March, even if a raise was entered in April and back-dated.
3. Running payroll twice for the same period must not pay anyone twice.

PayDay is a small version of that service. It also has an AI HR agent that answers plain English questions about the asking tenant's data and nothing else.

## Data model

All tables live in one MySQL schema. Every business table has a `tenant_id` column.

| table | purpose | notes |
|---|---|---|
| `tenants` | one row per company | |
| `employees` | stable identity: number, name, manager, hire date | never versioned |
| `employee_versions` | title, department, salary over time | `[valid_from, valid_to)` half-open range, open end is `9999-12-31` |
| `pto_ledger` | append-only log of accruals, usage and adjustments | balance is never stored, it is `SUM(days)` |
| `payroll_runs` | one row per tenant per pay period | unique `(tenant_id, period)`, `@Version` column |
| `payslips` | one row per employee per run | unique `(payroll_run_id, employee_id)` |

Pay periods are calendar months, written as `YYYY-MM`.

## Effective dating

A version row is never updated in place except to close it. A change dated D does this inside one transaction:

1. Lock the employee row (`SELECT ... FOR UPDATE`) so two changes for the same person run one after the other.
2. Find the version that contains D. If D equals its `valid_from`, the change is rejected (two versions cannot start on the same day, use a later date).
3. Reject the change if any version starts after D. Back-dating in front of a future version would need a split, which is out of scope for v1.
4. Set `valid_to = D` on the current version and insert a new one with `valid_from = D, valid_to = 9999-12-31`.

A point-in-time read for date X is:

```sql
SELECT * FROM employee_versions
WHERE tenant_id = ? AND employee_id = ? AND valid_from <= ? AND valid_to > ?
```

Because ranges are half-open and never overlap, at most one row matches. The service also checks for overlap before every insert, and a unique key on `(employee_id, valid_from)` backs that up in the database. MySQL has no exclusion constraint, so the row lock plus the check is the real guard.

## Tenant isolation

1. A servlet filter reads `X-Tenant-Id` on every `/api/**` request. A missing or unknown tenant gets a 400 before any controller runs. The value is stored in `TenantContext`, a thread-local that is cleared in a `finally` block.
2. Every tenant-owned entity carries a Hibernate `@Filter` with the condition `tenant_id = :tenantId`.
3. A custom `JpaTransactionManager` turns that filter on for every new `EntityManager` it opens, using the id in `TenantContext`. Open-session-in-view is off, so every query runs in a transaction that went through this path.
4. Hibernate filters do not apply to `EntityManager.find`, so the repositories never use `findById` for tenant data. They use JPQL lookups (`findScopedById`) which the filter does cover.
5. New rows get `tenant_id` from `TenantContext` in a `@PrePersist` hook, so a caller cannot set it.
6. Raw JDBC batch inserts (payslips) pass the tenant id explicitly from the same context.

A request for another tenant's employee finds no row and returns 404, which also avoids telling the caller that the id exists.

## API

All endpoints are under `/api` and need `X-Tenant-Id`. Errors use RFC 7807 problem details.

| method | path | what it does |
|---|---|---|
| POST | `/api/employees` | create employee plus first version |
| GET | `/api/employees?q=` | search by name |
| GET | `/api/employees/{id}?asOf=2027-03-01` | point-in-time read |
| GET | `/api/employees/{id}/history` | all versions |
| POST | `/api/employees/{id}/changes` | new effective-dated version |
| GET | `/api/employees/{id}/reports` | direct reports |
| GET | `/api/employees/{id}/pto?asOf=` | balance computed from the ledger |
| POST | `/api/employees/{id}/pto/usage` | book time off, rejected if balance is too low |
| POST | `/api/pto/accruals?month=2027-03` | accrue 1.25 days for each active employee, safe to repeat |
| POST | `/api/payroll-runs` | run payroll for a period, takes `Idempotency-Key` |
| GET | `/api/payroll-runs/{id}` | run summary |
| GET | `/api/payroll-runs/{id}/payslips` | payslips for a run |
| GET | `/api/employees/{id}/payslips/{period}` | one payslip |
| POST | `/api/agent/ask` | ask the HR agent a question |

## Payroll run

1. Look up a run for `(tenant, period)`. If one exists, return it with 200. If the `Idempotency-Key` was used before for a different period, return 422.
2. Insert a new run with status `RUNNING`. The unique key on `(tenant_id, period)` means only one of two concurrent requests can insert. The loser catches the constraint error and returns the winner's run.
3. Load employees in pages of 500. For each page, load every version that overlaps the period in one query.
4. Gross pay for an employee is the sum over overlapping versions of `annual_salary / 12 * days_in_overlap / days_in_month`. A raise on the 16th of a 31 day month pays 15/31 at the old rate and 16/31 at the new one.
5. Payslips are written with a JDBC batch insert. Status moves to `COMPLETED` with totals, guarded by `@Version` so a stale writer fails instead of overwriting.

## AI HR agent

`POST /api/agent/ask` sends the question to Claude with four read-only tools:

| tool | input |
|---|---|
| `get_employee` | `name_or_id`, optional `as_of_date` |
| `get_pto_balance` | `employee_id` |
| `get_payslip` | `employee_id`, `period` |
| `list_direct_reports` | `manager_id` |

None of the tools takes a tenant id. The tool code calls the normal service layer, which reads the tenant from `TenantContext`, which came from the request header. The model can ask for any employee id it likes, but the filter only ever returns rows from the caller's tenant. Prompt injection can change what the model asks for, not which tenant answers.

The response has the answer text and a list of the tool calls made. An eval set of 50 questions in `eval/questions.json` checks accuracy and scans every answer for names and ids that belong to other tenants.

## Out of scope for v1

Taxes and deductions, terminations, multi-currency, authentication beyond a header (a JWT claim would replace the header in a real deployment), back-dated changes that split a future version.
