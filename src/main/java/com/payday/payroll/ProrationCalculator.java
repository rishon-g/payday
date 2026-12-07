package com.payday.payroll;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * monthly gross pay from the versions active in that month. each version pays
 * salary / 12 * (days it covers / days in month), so a raise on the 16th of a
 * 31 day month pays 15/31 at the old rate and 16/31 at the new one.
 */
public final class ProrationCalculator {

    /** salary over a half open range [from, to) */
    public record Slice(BigDecimal annualSalary, LocalDate from, LocalDate to) {
    }

    public record PayLine(BigDecimal grossPay, int daysPaid) {
    }

    private static final BigDecimal MONTHS = BigDecimal.valueOf(12);

    private ProrationCalculator() {
    }

    /** returns null if none of the slices touch the month (not hired yet) */
    public static PayLine calculate(List<Slice> slices, YearMonth period) {
        LocalDate start = period.atDay(1);
        LocalDate endExclusive = period.plusMonths(1).atDay(1);
        BigDecimal daysInMonth = BigDecimal.valueOf(period.lengthOfMonth());

        BigDecimal gross = BigDecimal.ZERO;
        int daysPaid = 0;
        for (Slice s : slices) {
            LocalDate from = s.from().isAfter(start) ? s.from() : start;
            LocalDate to = s.to().isBefore(endExclusive) ? s.to() : endExclusive;
            long days = ChronoUnit.DAYS.between(from, to);
            if (days <= 0) {
                continue;
            }
            daysPaid += (int) days;
            // keep lots of scale here and only round the final number
            gross = gross.add(s.annualSalary()
                    .multiply(BigDecimal.valueOf(days))
                    .divide(MONTHS.multiply(daysInMonth), 10, RoundingMode.HALF_EVEN));
        }
        if (daysPaid == 0) {
            return null;
        }
        return new PayLine(gross.setScale(2, RoundingMode.HALF_EVEN), daysPaid);
    }
}
