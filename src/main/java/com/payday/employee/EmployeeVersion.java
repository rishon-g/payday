package com.payday.employee;

import com.payday.tenant.TenantScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.Filter;

/**
 * title, department and salary for one stretch of time. the range is half open:
 * validFrom <= day < validTo. rows are never edited except to close them.
 */
@Entity
@Table(name = "employee_versions")
@Filter(name = TenantScoped.FILTER)
public class EmployeeVersion extends TenantScoped {

    public static final LocalDate OPEN_END = LocalDate.of(9999, 12, 31);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(nullable = false, updatable = false)
    private String title;

    @Column(nullable = false, updatable = false)
    private String department;

    @Column(name = "annual_salary", nullable = false, updatable = false)
    private BigDecimal annualSalary;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private LocalDate validFrom;

    // the only column that can change, and only from OPEN_END to a real date
    @Column(name = "valid_to", nullable = false)
    private LocalDate validTo;

    protected EmployeeVersion() {
    }

    public EmployeeVersion(Long employeeId, String title, String department, BigDecimal annualSalary,
                           LocalDate validFrom) {
        this.employeeId = employeeId;
        this.title = title;
        this.department = department;
        this.annualSalary = annualSalary;
        this.validFrom = validFrom;
        this.validTo = OPEN_END;
    }

    void closeOn(LocalDate day) {
        if (!validTo.equals(OPEN_END)) {
            throw new IllegalStateException("version " + id + " is already closed");
        }
        if (!day.isAfter(validFrom)) {
            throw new IllegalStateException("close date must be after valid_from");
        }
        this.validTo = day;
    }

    public boolean contains(LocalDate day) {
        return !validFrom.isAfter(day) && validTo.isAfter(day);
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getTitle() {
        return title;
    }

    public String getDepartment() {
        return department;
    }

    public BigDecimal getAnnualSalary() {
        return annualSalary;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public LocalDate getValidTo() {
        return validTo;
    }
}
