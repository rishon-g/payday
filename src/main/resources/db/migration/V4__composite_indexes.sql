-- tenant_id goes first in every composite index so each tenant's rows sit
-- together and the "tenant_id = ?" the filter adds is always a prefix match.

-- point in time lookup: tenant, employee, then the range columns
CREATE INDEX ix_versions_tenant_emp_from ON employee_versions (tenant_id, employee_id, valid_from, valid_to);

-- covering index for the balance query, sum(days) never touches the table rows
CREATE INDEX ix_pto_tenant_emp_date ON pto_ledger (tenant_id, employee_id, entry_date, entry_type, days);

-- one payslip per employee per month, and the lookup by (employee, period)
CREATE UNIQUE INDEX uk_payslips_emp_period ON payslips (tenant_id, employee_id, period);

-- direct reports come back already sorted, no filesort
CREATE INDEX ix_employees_tenant_manager ON employees (tenant_id, manager_id, last_name, first_name);

-- name search walks names in order and can stop at the limit
CREATE INDEX ix_employees_tenant_name ON employees (tenant_id, last_name, first_name);
