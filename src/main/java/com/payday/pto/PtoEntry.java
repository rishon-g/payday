package com.payday.pto;

import com.payday.tenant.TenantScoped;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.Immutable;

/** one line in the pto ledger. never updated, balance is the sum of days */
@Entity
@Immutable
@Table(name = "pto_ledger")
@Filter(name = TenantScoped.FILTER)
public class PtoEntry extends TenantScoped {

    public enum Type { ACCRUAL, USAGE, ADJUSTMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false)
    private Type entryType;

    @Column(nullable = false)
    private BigDecimal days;

    private String note;

    @Column(name = "source_key")
    private String sourceKey;

    protected PtoEntry() {
    }

    public PtoEntry(Long employeeId, LocalDate entryDate, Type entryType, BigDecimal days, String note,
                    String sourceKey) {
        this.employeeId = employeeId;
        this.entryDate = entryDate;
        this.entryType = entryType;
        this.days = days;
        this.note = note;
        this.sourceKey = sourceKey;
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public LocalDate getEntryDate() {
        return entryDate;
    }

    public Type getEntryType() {
        return entryType;
    }

    public BigDecimal getDays() {
        return days;
    }

    public String getNote() {
        return note;
    }
}
