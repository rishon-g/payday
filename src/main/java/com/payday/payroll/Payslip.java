package com.payday.payroll;

import com.payday.tenant.TenantScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "payslips")
@Filter(name = TenantScoped.FILTER)
public class Payslip extends TenantScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payroll_run_id", nullable = false)
    private Long payrollRunId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(nullable = false, columnDefinition = "char(7)")
    private String period;

    @Column(name = "gross_pay", nullable = false)
    private BigDecimal grossPay;

    @Column(name = "days_paid", nullable = false)
    private int daysPaid;

    protected Payslip() {
    }

    public Payslip(Long payrollRunId, Long employeeId, String period, BigDecimal grossPay, int daysPaid) {
        this.payrollRunId = payrollRunId;
        this.employeeId = employeeId;
        this.period = period;
        this.grossPay = grossPay;
        this.daysPaid = daysPaid;
    }

    public Long getId() {
        return id;
    }

    public Long getPayrollRunId() {
        return payrollRunId;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getPeriod() {
        return period;
    }

    public BigDecimal getGrossPay() {
        return grossPay;
    }

    public int getDaysPaid() {
        return daysPaid;
    }
}
