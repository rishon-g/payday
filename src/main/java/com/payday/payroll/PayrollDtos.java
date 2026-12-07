package com.payday.payroll;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

public final class PayrollDtos {

    private PayrollDtos() {
    }

    public record RunRequest(@NotNull YearMonth period) {
    }

    public record RunView(Long id, YearMonth period, PayrollRun.Status status, int employeeCount,
                          BigDecimal totalGross, Instant startedAt, Instant completedAt, String idempotencyKey) {
        static RunView of(PayrollRun r) {
            return new RunView(r.getId(), r.getPeriod(), r.getStatus(), r.getEmployeeCount(), r.getTotalGross(),
                    r.getStartedAt(), r.getCompletedAt(), r.getIdempotencyKey());
        }
    }

    /** created is false when an earlier run for the same period was returned */
    public record RunOutcome(RunView run, boolean created) {
    }

    public record PayslipView(Long id, Long employeeId, String employeeNumber, String firstName, String lastName,
                              String period, BigDecimal grossPay, int daysPaid) {
    }
}
