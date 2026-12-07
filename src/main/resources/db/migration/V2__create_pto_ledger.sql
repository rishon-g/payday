-- append only. balance = SUM(days), accruals are positive, usage is negative
CREATE TABLE pto_ledger (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id    BIGINT       NOT NULL,
    employee_id  BIGINT       NOT NULL,
    entry_date   DATE         NOT NULL,
    entry_type   VARCHAR(20)  NOT NULL,
    days         DECIMAL(6,2) NOT NULL,
    note         VARCHAR(200) NULL,
    -- set for accruals (ACCRUAL:2027-03) so running the same month twice is a no-op
    source_key   VARCHAR(40)  NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_pto_source (employee_id, source_key),
    CONSTRAINT fk_pto_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT fk_pto_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_pto_type CHECK (entry_type IN ('ACCRUAL', 'USAGE', 'ADJUSTMENT'))
);
