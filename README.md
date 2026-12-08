# PayDay

[![ci](https://github.com/rishon-g/payday/actions/workflows/ci.yml/badge.svg)](https://github.com/rishon-g/payday/actions/workflows/ci.yml)
[![k8s load test](https://github.com/rishon-g/payday/actions/workflows/k8s-load.yml/badge.svg)](https://github.com/rishon-g/payday/actions/workflows/k8s-load.yml)
![line coverage](https://img.shields.io/badge/line%20coverage-87.8%25-brightgreen)
![java](https://img.shields.io/badge/java-21-blue)
![spring boot](https://img.shields.io/badge/spring%20boot-3.5-6db33f)

A multi-tenant payroll and PTO service, built as a small version of what an HR platform does every day. One Spring Boot app runs pay and time off for 25 companies and 10,000 employees out of one MySQL schema. Every salary change is effective dated, so it can say what someone earned on any past day, and payroll for a month always uses the pay that was in effect that month. An LLM HR assistant answers plain English questions through read-only tools that can only see the asking company's data.

![Employee timeline in the admin UI](docs/screenshots/employee-timeline.png)

## Results

Everything here was measured, and each row links to how.

| | result |
|---|---|
| payroll speed | a full run for 9,664 payslips went from 6,147 ms to 673 ms (9.1x) after batching ([details](docs/performance.md)) |
| load | 412 req/s at 50 virtual users on Kubernetes, p95 13.6 ms, p99 33.7 ms, 0 errors in 132,724 requests ([details](docs/performance.md#kubernetes-load-test)) |
| autoscaling | the HPA grew the app from 2 to 5 pods under that load ([details](docs/performance.md#kubernetes-load-test)) |
| zero-downtime deploys | a rolling restart replaced every pod in 147 s with 0 failed requests out of 108,483 ([details](docs/performance.md#kubernetes-load-test)) |
| tests | 66 tests, 30 of them against real MySQL in Testcontainers, 87.8% line coverage, and CI fails below 80% ([workflow](.github/workflows/ci.yml)) |
| HR agent | 50 of 50 eval questions correct, 0 cross-tenant leaks, all 8 prompt injection attempts refused ([details](docs/agent-eval.md)) |

<p>
  <img src="docs/screenshots/payroll.png" alt="Payroll runs and payslips" width="49%">
  <img src="docs/screenshots/ask-hr.png" alt="Ask HR answering with the tool calls it made" width="49%">
</p>

## Problems worth reading about

### Keeping 25 companies apart in one schema

All tenants share tables, with a `tenant_id` on every row ([ADR 0001](docs/adr/0001-shared-schema-tenancy.md) has the tradeoff against a database per tenant). A filter reads `X-Tenant-Id` into a thread-local, and a custom `JpaTransactionManager` switches on a Hibernate filter for every transaction it opens, so no repository method can forget the `WHERE tenant_id = ?`. One trap: Hibernate filters don't apply to `EntityManager.find`, so plain `findById` would skip them. The repositories use JPQL lookups instead, and a test pins that down.

### Answering "what was her salary on March 1?"

Job history is stored as versions with half-open `[valid_from, valid_to)` ranges, and old versions are closed, never edited. A change locks the employee row, closes the current version and inserts the next one in one transaction. MySQL has no exclusion constraint to stop overlapping ranges, so the row lock plus an overlap check in the service does that job. The admin UI shows the history as a timeline you can scrub through by date.

### Payroll that is safe to run twice

A unique key on `(tenant_id, period)` plus an `Idempotency-Key` header means a retried or double-clicked run gives back the same result. When two requests race, the loser catches the constraint error and returns the winner's run. Retrying a failed run is guarded by optimistic locking (`@Version`). PTO works the same way: the balance is never stored, it is `SUM(days)` over an append-only ledger, and monthly accruals carry a source key so running a month twice adds nothing.

### Making payroll 9x faster

The first version loaded each employee and their versions one at a time. It now pages through employees 500 at a time, loads all their versions in one `IN` query and writes payslips with one JDBC batch (`rewriteBatchedStatements=true`). Point-in-time reads take 1 to 2 ms. Composite indexes on `(tenant_id, employee_id, valid_from)` cut the rows each read touches from 4 to 1, though at this data size most of that time is the round trip. The [performance notes](docs/performance.md) have the EXPLAIN output.

### Deploys that drop nothing

The app runs on Kubernetes with a rolling update that never goes below the current pod count (`maxUnavailable: 0`). Each pod waits 15 s in `preStop` so it leaves the Service before Spring starts its graceful shutdown. The HPA waits 90 s before scaling up, since a fresh JVM burns CPU while it warms up and would otherwise look like load. A GitHub Actions job builds a kind cluster on every change to the deploy files, runs k6 against it and fails if a single request fails during a rollout.

### An LLM agent that can't leak another tenant

The HR agent (Claude Haiku 5.5 or Gemini 3.5 Flash-Lite, picked with `payday.agent.provider`) gets four read-only tools, and none of them take a tenant id. The tenant always comes from the HTTP request, so a prompt injection can change what the model asks for but not which company answers. A 50 question eval checks correctness and scans every answer and tool result for employee ids, numbers and names that belong to other tenants.

## Architecture

```mermaid
flowchart LR
    UI[React admin UI] -->|X-Tenant-Id| API
    subgraph app[Spring Boot service]
        API[REST controllers] --> F[TenantHeaderFilter]
        F --> SVC[Employee, PTO and payroll services]
        AG[HR agent loop] --> TOOLS[4 read-only tools]
        TOOLS --> SVC
        SVC --> TX[Tenant-aware transaction manager<br/>turns on Hibernate tenant filter]
    end
    API --> AG
    AG <-->|tool use| CL[Claude Haiku 5.5<br/>or Gemini 3.5 Flash-Lite]
    TX --> DB[(MySQL 8.4<br/>shared schema, tenant_id on every row)]
```

Built with Java 21, Spring Boot 3.5, MySQL 8.4 and Flyway on the backend, React 19 with TypeScript and Vite for the admin UI, and Docker, Kubernetes (kind), GitHub Actions and k6 for running and testing it. More detail is in [docs/design.md](docs/design.md).

## Running it

Needs Java 21+, Docker and Node 20+.

```bash
docker compose up -d
```

```bash
./mvnw -q -DskipTests package
```

```bash
java -jar target/payday.jar --spring.main.web-application-type=none --payday.seed.enabled=true
```

```bash
java -jar target/payday.jar
```

The seeder makes 25 tenants, 10,000 employees, 23,385 version rows and 142,364 PTO ledger rows in about 3 seconds, with fixed random seeds so the data is the same every time. The API is then on port 8080:

```bash
curl -H "X-Tenant-Id: 1" "localhost:8080/api/employees/1?asOf=2025-06-01"
```

Admin UI (proxies `/api` to port 8080, set `PAYDAY_API` to change it):

```bash
cd frontend && npm install && npm run dev
```

To look at the UI without MySQL or the backend, `npm run dev:mock` runs it on built-in sample data.

The HR agent needs an API key. Gemini has a free tier, so the full eval costs nothing there. Claude Haiku 5.5 costs about $0.10 per eval run and is billed separately from a Claude subscription. Without a key the endpoint returns 503 and the eval refuses to start:

```bash
GEMINI_API_KEY=... java -jar target/payday.jar --spring.main.web-application-type=none --payday.agent.provider=gemini --payday.eval.enabled=true --payday.eval.delay-ms=4000
```

`k8s/up.sh` brings the whole stack up in a local kind cluster with autoscaling. It wants more than 8 GB of RAM, which is why the load test runs in [CI](.github/workflows/k8s-load.yml).

<details>
<summary>API</summary>

| method | path | what it does |
|---|---|---|
| POST | `/api/employees` | create an employee and their first version |
| GET | `/api/employees?q=` | search by name or employee number |
| GET | `/api/employees/{id}?asOf=` | point-in-time read |
| GET | `/api/employees/{id}/history` | every version |
| POST | `/api/employees/{id}/changes` | new effective-dated version (closes the old one) |
| GET | `/api/employees/{id}/reports` | direct reports |
| GET | `/api/employees/{id}/pto?asOf=` | PTO balance summed from the ledger |
| POST | `/api/employees/{id}/pto/usage` | book time off, 422 if the balance is too low |
| POST | `/api/pto/accruals?month=` | monthly accrual of 1.25 days, safe to repeat |
| POST | `/api/payroll-runs` | run payroll for a month, takes `Idempotency-Key` |
| GET | `/api/payroll-runs/{id}/payslips` | payslips for a run |
| GET | `/api/employees/{id}/payslips/{period}` | one payslip |
| POST | `/api/agent/ask` | ask the HR agent, returns the answer and the tool calls it made |

Every error is an RFC 7807 problem response.

</details>

<details>
<summary>Project layout</summary>

```text
src/main/java/com/payday
  tenant/      TenantContext, header filter, tenant-aware transaction manager
  employee/    effective-dated employees and versions
  pto/         ledger, balances, accruals
  payroll/     runs, payslips, proration
  agent/       tool-use loop, Claude and Gemini backends, read-only tools
  eval/        eval scorer and runner
  tools/       seeder and timing harness
src/main/resources/db/migration   Flyway V1 to V4
frontend/      React admin UI
.github/       CI with the coverage gate, kind load test
k8s/           kind config, manifests, up.sh
load/          k6 script
eval/          questions.json
docs/          design doc, ADRs, performance and eval results
```

</details>

## Known limits

There is no login. The tenant comes from a header, which is fine for a demo and would sit behind an auth gateway in a real deployment. The HPA allows 6 pods but 50 virtual users only ever needed 5. The tenant picker in the UI shows ids because there is no tenant list endpoint yet.

## At much larger scale

At tens of millions of users the same design would need a few changes. The shared schema would be sharded by `tenant_id`, with the biggest customers on their own shards. Payroll would move to an async job queue so a run doesn't hold an HTTP request open, with one worker per tenant shard. Point-in-time reads for today are the hot path, so they could come from a cache keyed by `(tenant, employee)` and cleared when a new version is written. Name search would move to a search index, since `LIKE '%name%'` scans every employee in the tenant.
