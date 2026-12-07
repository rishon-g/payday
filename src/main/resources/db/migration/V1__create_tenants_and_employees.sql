CREATE TABLE tenants (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    name        VARCHAR(120) NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenants_name (name)
);

CREATE TABLE employees (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id        BIGINT       NOT NULL,
    employee_number  VARCHAR(20)  NOT NULL,
    first_name       VARCHAR(80)  NOT NULL,
    last_name        VARCHAR(80)  NOT NULL,
    email            VARCHAR(160) NOT NULL,
    manager_id       BIGINT       NULL,
    hire_date        DATE         NOT NULL,
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_employees_number (tenant_id, employee_number),
    CONSTRAINT fk_employees_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT fk_employees_manager FOREIGN KEY (manager_id) REFERENCES employees (id)
);

-- one row per period of time where title/department/salary stayed the same.
-- ranges are half open: valid_from <= day < valid_to. open ended = 9999-12-31
CREATE TABLE employee_versions (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    tenant_id      BIGINT        NOT NULL,
    employee_id    BIGINT        NOT NULL,
    title          VARCHAR(120)  NOT NULL,
    department     VARCHAR(80)   NOT NULL,
    annual_salary  DECIMAL(12,2) NOT NULL,
    valid_from     DATE          NOT NULL,
    valid_to       DATE          NOT NULL DEFAULT '9999-12-31',
    created_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_versions_start (employee_id, valid_from),
    CONSTRAINT fk_versions_tenant FOREIGN KEY (tenant_id) REFERENCES tenants (id),
    CONSTRAINT fk_versions_employee FOREIGN KEY (employee_id) REFERENCES employees (id),
    CONSTRAINT ck_versions_range CHECK (valid_from < valid_to),
    CONSTRAINT ck_versions_salary CHECK (annual_salary >= 0)
);
