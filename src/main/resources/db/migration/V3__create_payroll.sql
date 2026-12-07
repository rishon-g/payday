CREATE TABLE payroll_runs (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id        BIGINT        NOT NULL,
    period           CHAR(7)       NOT NULL,
    status           VARCHAR(20)   NOT NULL,
    idempotency_key  VARCHAR(80)   NULL,
    employee_count   INT           NOT NULL DEFAULT 0,
    total_gross      DECIMAL(14,2) NOT NULL DEFAULT 0,
    started_at       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at     TIMESTAMP     NULL,
    version          INT           NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    -- only one run per tenant per month, this is what makes runs idempotent
    UNIQUE KEY uk_runs_period (tenant_id, period),
    UNIQUE KEY uk_runs_idem (tenant_id, idempotency_key),
    CONSTRAINT fk_runs_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id)
);

CREATE TABLE payslips (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id       BIGINT        NOT NULL,
    payroll_run_id  BIGINT        NOT NULL,
    employee_id     BIGINT        NOT NULL,
    period          CHAR(7)       NOT NULL,
    gross_pay       DECIMAL(12,2) NOT NULL,
    days_paid       INT           NOT NULL,
    created_at      TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payslips_run_emp (payroll_run_id, employee_id),
    CONSTRAINT fk_payslips_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT fk_payslips_run FOREIGN KEY (payroll_run_id) REFERENCES payroll_runs (id),
    CONSTRAINT fk_payslips_employee FOREIGN KEY (employee_id) REFERENCES employees (id)
);
