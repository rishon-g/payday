# ADR 0001: shared schema with a tenant_id column

Status: accepted, 2026-12-07

## Context

PayDay serves many companies from one deployment. The three usual options for storing their data are:

1. One database (or MySQL schema) per tenant.
2. One shared schema where every table has a `tenant_id` column.
3. A hybrid: shared schema for small tenants, a dedicated database for large ones.

The seed data is 25 tenants and 10,000 employees. Most tenants are small (a few hundred employees).

## Decision

Use one shared schema with a `tenant_id` column on every tenant-owned table. Enforce it in the app with a Hibernate filter that turns on for every transaction, plus `tenant_id` as the first column of every composite index.

## Why

- Migrations run once. With a database per tenant, a Flyway change has to run 25 times and can half-fail.
- One connection pool. A pool per tenant at 10 connections each is 250 connections for 25 tenants, which MySQL's default `max_connections` of 151 cannot take.
- Cross-tenant work (seeding, platform metrics) is a normal query.
- Adding a tenant is an insert, not a provisioning job.

## Trade-offs

- A bug that skips the filter leaks data. This is the big risk. It is handled by turning the filter on in the transaction manager (not per query), never using `EntityManager.find` for tenant data, and an integration test that reads another tenant's employee and expects 404.
- One noisy tenant can slow everyone down. Composite indexes that start with `tenant_id` keep each tenant's scans short, and payroll works in batches.
- A single tenant cannot easily be backed up or deleted on its own. A per-tenant export would be needed for that.
- Some customers require physical separation. The hybrid option (3) is the path for them later. The `tenant_id` column makes moving one tenant out a `WHERE tenant_id = ?` copy.

## At much larger scale

With millions of users, the shared schema would be sharded by `tenant_id`, so each shard still uses this same design with fewer tenants on it.
