package com.payday.pto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

public final class PtoDtos {

    private PtoDtos() {
    }

    public record PtoBalance(Long employeeId, LocalDate asOf, BigDecimal accrued, BigDecimal used,
                             BigDecimal adjusted, BigDecimal balance) {
    }

    public record UsageRequest(
            @NotNull LocalDate date,
            @NotNull @DecimalMin("0.5") @DecimalMax("30") BigDecimal days,
            @Size(max = 200) String note) {
    }

    public record EntryView(Long id, LocalDate entryDate, PtoEntry.Type type, BigDecimal days, String note) {
        static EntryView of(PtoEntry e) {
            return new EntryView(e.getId(), e.getEntryDate(), e.getEntryType(), e.getDays(), e.getNote());
        }
    }

    public record AccrualResult(YearMonth month, int entriesCreated) {
    }
}
