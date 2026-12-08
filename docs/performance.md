# Performance

## Setup

- Data: `Seeder` with fixed random seeds. 25 tenants (31 to 769 employees each), 10,000 employees, 23,385 version rows, 142,364 PTO ledger rows.
- Machine: Apple Silicon MacBook, MySQL 8.4 in Docker (docker-compose defaults), app on JDK 24 with the default Hikari pool of 10.
- Harness: `com.payday.tools.Bench`. It calls the real service layer, so every number includes Hibernate, the tenant filter, a transaction and the round trip to MySQL. Each operation gets 200 warm-up calls and then 2,000 timed calls on random employees from random tenants.
- Payroll: one run per tenant for June 2026, 9,664 payslips in total (employees hired after June get none). Runs are deleted before timing so every run does real work.

Commands:

```bash
java -jar target/payday.jar --spring.main.web-application-type=none --payday.seed.enabled=true
java -jar target/payday.jar --spring.main.web-application-type=none --payday.bench.enabled=true --payday.bench.label=after
```

## Results

Before is commit `76bf72e` (Phase 3 code plus the seeder and harness, schema V1 to V3). After is the perf commit (V4 indexes, batched payroll, `rewriteBatchedStatements=true`).

| operation | p50 before | p50 after | p95 before | p95 after |
|---|---|---|---|---|
| point-in-time employee read | 1.26 ms | 1.40 ms | 2.22 ms | 2.32 ms |
| PTO balance | 1.15 ms | 1.16 ms | 1.49 ms | 1.66 ms |
| direct reports | 1.12 ms | 1.13 ms | 1.30 ms | 1.28 ms |
| name search | 1.62 ms | 1.51 ms | 1.94 ms | 1.75 ms |
| payslip lookup | 1.03 ms | 1.01 ms | 1.10 ms | 1.49 ms |

| payroll run, June 2026 | before | after |
|---|---|---|
| all 25 tenants, 9,664 payslips | 6,147 ms | 673 ms |
| largest tenant (769 employees) | 509 ms | 65 ms |
| p95 across tenants | 488 ms | 33 ms |

Payroll for the whole dataset is 9.1 times faster. The single-row reads did not change in any way that is bigger than run-to-run noise.

## What EXPLAIN showed

The single-row reads were already fast before V4. MySQL builds an index for every foreign key and unique key, so the Phase 2 schema already had `(employee_id, valid_from)` on versions, `(employee_id, source_key)` on the PTO ledger and `employee_id` on payslips. Before V4:

| query | key used | rows examined | extra |
|---|---|---|---|
| version as of a date | `uk_versions_start` | 4 | index condition |
| PTO balance | `uk_pto_source` | 14 | reads table rows, temporary table |
| direct reports | `fk_employees_manager` | 1 | filesort |
| payslip by employee and period | `fk_payslips_employee` | 1 | filters on period after the lookup |
| name search | `uk_employees_number` (tenant prefix) | 769 | filesort |

After V4:

| query | key used | rows examined | extra |
|---|---|---|---|
| version as of a date | `ix_versions_tenant_emp_from` | 1 | index condition |
| PTO balance | `ix_pto_tenant_emp_date` | 1 range | covering index, no table reads |
| versions for a page of 500 employees | `ix_versions_tenant_emp_from` | about 1 per employee | index condition |
| payslip by employee and period | `uk_payslips_emp_period` | const | unique lookup |

So the indexes cut the rows touched per query (4 to 1 for versions, 14 rows to a covering scan for PTO), but at about 1 ms per call the time is mostly the round trip, the transaction and Hibernate. At this data size the indexes matter more for the future (a PTO ledger with 10 years of rows, payslips with 100 runs) than for today's latency.

Name search still scans every employee in the tenant because of the leading `%` in `LIKE '%smith%'`. A prefix search or a full-text index would fix it. At 769 rows per tenant it is under 2 ms, so it was left alone.

## Where the time actually went

Phase 3 payroll did this for every employee:

1. one `SELECT` for the versions overlapping the month
2. one `INSERT` for the payslip (Hibernate cannot batch inserts with `IDENTITY` ids)

That is about 19,300 round trips for 9,664 payslips, which lines up with 6.1 s at roughly 0.3 ms per trip.

The batched version does this per page of 500 employees:

1. one `SELECT` for the page of employees (keyset paging on `id`)
2. one `SELECT ... WHERE employee_id IN (...)` for all their versions
3. one JDBC batch insert for the payslips, which the MySQL driver rewrites into a multi-row `INSERT` because of `rewriteBatchedStatements=true`

For 25 tenants that is about 100 round trips in total. The JDBC insert skips the Hibernate filter, so it passes `tenant_id` from `TenantContext` by hand. The whole run is still one transaction, so a failure leaves no partial payslips.

## Kubernetes load test

Run by `.github/workflows/k8s-load.yml` on a GitHub runner (4 CPUs, 15 GB) in a one-node kind cluster, using the manifests as they are in `k8s/`: 2 to 6 app pods at 250m CPU request and 1 CPU limit, HPA target 60% CPU, MySQL in a StatefulSet with 25 seeded tenants. The laptop (8 GB) could not host it, 6 JVM pods pushed it into 14 GB of swap and the pods kept failing health checks. Run from commit `dd3b99e`, GitHub Actions run 47947450047.

k6 hits the read endpoints (as-of lookup 30%, PTO 20%, history 15%, reports 15%, search 20%) across all 25 tenants, with only ids that belong to the tenant in the header.

| | run 1: scale out | run 2: rolling deploy |
|---|---|---|
| load | ramp to 50 VUs over 1 min, hold 4 min | 30 VUs for 6.5 min |
| requests | 132,724 | 108,483 |
| throughput | 412 req/s | 271 req/s |
| failed requests | 0 | 0 |
| p50 | 2.6 ms | 2.5 ms |
| p95 | 13.6 ms | 12.5 ms |
| p99 | 33.7 ms | 29.7 ms |

HPA during run 1 (replicas logged every 5 s):

| time after load start | replicas |
|---|---|
| 0 s | 2 |
| 129 s | 4 |
| 265 s | 5 |

It stopped at 5 of the allowed 6. Scale-up waits 90 s and adds at most 2 pods a minute (so JVM warmup isn't read as load), and by the time the fifth pod was warm the average CPU was back under 60%, so 50 VUs never needed a sixth.

Run 2 started `kubectl rollout restart` 60 s into the load. All pods were replaced one at a time in 147 s (maxSurge 1, maxUnavailable 0, 15 s preStop sleep, Spring graceful shutdown) and k6 saw no failed requests out of 108,483, which is what the job checks.
