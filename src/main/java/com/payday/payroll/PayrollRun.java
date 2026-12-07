package com.payday.payroll;

import com.payday.tenant.TenantScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import org.hibernate.annotations.Filter;

@Entity
@Table(name = "payroll_runs")
@Filter(name = TenantScoped.FILTER)
public class PayrollRun extends TenantScoped {

    public enum Status { RUNNING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, columnDefinition = "char(7)")
    private String period;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "idempotency_key", updatable = false)
    private String idempotencyKey;

    @Column(name = "employee_count", nullable = false)
    private int employeeCount;

    @Column(name = "total_gross", nullable = false)
    private BigDecimal totalGross = BigDecimal.ZERO;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    // two writers on the same run (say, two retries of a failed run) can't both win
    @Version
    private int version;

    protected PayrollRun() {
    }

    public PayrollRun(YearMonth period, String idempotencyKey, Instant now) {
        this.period = period.toString();
        this.idempotencyKey = idempotencyKey;
        this.status = Status.RUNNING;
        this.startedAt = now;
    }

    void complete(int employeeCount, BigDecimal totalGross, Instant now) {
        if (status != Status.RUNNING) {
            throw new IllegalStateException("run " + id + " is " + status + ", not RUNNING");
        }
        this.status = Status.COMPLETED;
        this.employeeCount = employeeCount;
        this.totalGross = totalGross;
        this.completedAt = now;
    }

    void fail() {
        this.status = Status.FAILED;
    }

    void restart(Instant now) {
        if (status != Status.FAILED) {
            throw new IllegalStateException("only failed runs can restart");
        }
        this.status = Status.RUNNING;
        this.startedAt = now;
        this.completedAt = null;
    }

    public Long getId() {
        return id;
    }

    public YearMonth getPeriod() {
        return YearMonth.parse(period);
    }

    public Status getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public int getEmployeeCount() {
        return employeeCount;
    }

    public BigDecimal getTotalGross() {
        return totalGross;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public int getVersion() {
        return version;
    }
}
