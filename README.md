# PayDay

PayDay is a small multi-tenant payroll and PTO backend, built to work like a scaled-down version of an HR platform. One service runs pay and paid time off for 25 companies at once, and no company can ever read another company's rows. HR data is effective dated, so the app can answer "what was Maya's salary on March 1?" and payroll for a month always uses the salary that was in effect that month. An LLM HR assistant (Claude or Gemini) answers plain English questions using read-only tools that can only see the asking company's data.

![Employee timeline view](docs/screenshots/employee-timeline.png)

Java 21, Spring Boot 3.5, MySQL 8.4, Flyway, React + TypeScript (Vite), Docker, Kubernetes (kind), GitHub Actions, k6, Claude API (Anthropic Java SDK) or Gemini API.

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

How a request stays inside one tenant:

1. `TenantHeaderFilter` reads `X-Tenant-Id`, rejects missing or unknown tenants with a 400, and puts the id in a thread-local `TenantContext`.
2. A custom `JpaTransactionManager` turns on a Hibernate filter (`tenant_id = :tenantId`) for every transaction it opens.
3. Repositories never use `findById` for tenant data, because Hibernate filters don't apply to `EntityManager.find`. A test pins this down.
4. The HR agent's tools take no tenant id at all. The tenant always comes from the request, so a prompt injection can change what the model asks for but not which company answers.

More detail is in [docs/design.md](docs/design.md).

## Quick start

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

HR agent and eval. `payday.agent.provider` picks `claude` (default) or `gemini`. Gemini has a free tier, so the full 50 question eval costs nothing there. Claude Haiku 5.5 costs about $0.10 per run and is billed separately from a Claude subscription. Without a key the endpoint returns 503 and the eval refuses to start:

```bash
GEMINI_API_KEY=... java -jar target/payday.jar --spring.main.web-application-type=none --payday.agent.provider=gemini --payday.eval.enabled=true --payday.eval.delay-ms=4000
```

Kubernetes on kind, with autoscaling (`k8s/up.sh` brings the whole stack up locally, it wants more than 8 GB of RAM). The load test and rolling deploy run on every change to `k8s/`, `load/` or the Dockerfile in [.github/workflows/k8s-load.yml](.github/workflows/k8s-load.yml).

## API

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

Every error is RFC 7807 problem details.

## Results

All measured, not estimated. Sources are linked in the last column.

| area | result | source |
|---|---|---|
| payroll, all 25 tenants (9,664 payslips) | 6,147 ms before batching, 673 ms after (9.1x faster) | [performance.md](docs/performance.md) |
| payroll, largest tenant | 509 ms to 65 ms | [performance.md](docs/performance.md) |
| point-in-time reads | 1 to 2 ms, covered by composite indexes | [performance.md](docs/performance.md) |
| load test on Kubernetes | 412 req/s at 50 VUs, p95 13.6 ms, p99 33.7 ms, 0 errors in 132,724 requests | [performance.md](docs/performance.md#kubernetes-load-test) |
| autoscaling | HPA went from 2 to 5 pods under load (max is 6) | [performance.md](docs/performance.md#kubernetes-load-test) |
| rolling deploy | every pod replaced in 147 s under 30 VUs, 0 failed requests out of 108,483 | [performance.md](docs/performance.md#kubernetes-load-test) |
| tests | 66 (36 unit, 30 integration on real MySQL with Testcontainers), 87.8% line coverage, CI fails under 80% | [ci.yml](.github/workflows/ci.yml) |
| HR agent eval | 50 / 50 correct on Gemini 3.5 Flash-Lite, 0 cross-tenant leaks, 8 of 8 prompt injections refused | [agent-eval.md](docs/agent-eval.md) |

## Design decisions

- [ADR 0001: shared schema with a tenant_id column](docs/adr/0001-shared-schema-tenancy.md) instead of a database per tenant
- Version rows use half-open `[valid_from, valid_to)` ranges and are only ever closed, never edited. A change locks the employee row, closes the active version and inserts the next one. MySQL has no exclusion constraint, so the row lock plus a service-side overlap check is the guard.
- The PTO balance is never stored. It is `SUM(days)` over an append-only ledger, and accruals carry a source key so running a month twice adds nothing.
- Payroll is idempotent on a unique `(tenant_id, period)` key plus an `Idempotency-Key` header. When two requests race, the loser catches the constraint error and returns the winner's run. Retrying a failed run is guarded by `@Version`.
- Payroll pages through employees 500 at a time, loads their versions in one `IN` query and writes payslips with one JDBC batch. That took a full run from 6.1 s to 0.67 s.

## Project layout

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

## At much larger scale

At tens of millions of users the same design would need a few changes. The shared schema would be sharded by `tenant_id`, with the biggest customers on their own shards. Payroll would move to an async job queue so a run doesn't hold an HTTP request open, with one worker per tenant shard. Point-in-time reads for the current date are the hot path, so they could come from a cache keyed by `(tenant, employee)` that is cleared when a new version is written. Name search would move to a search index, since `LIKE '%name%'` scans every employee in the tenant.
