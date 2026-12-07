package com.payday.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import com.payday.payroll.ProrationCalculator.PayLine;
import com.payday.payroll.ProrationCalculator.Slice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProrationCalculatorTest {

    private static final LocalDate OPEN = LocalDate.of(9999, 12, 31);
    private static final YearMonth MARCH = YearMonth.of(2027, 3);

    @Test
    void fullMonthIsATwelfthOfSalary() {
        PayLine line = ProrationCalculator.calculate(
                List.of(new Slice(new BigDecimal("120000"), LocalDate.of(2026, 1, 1), OPEN)), MARCH);
        assertThat(line.grossPay()).isEqualByComparingTo("10000.00");
        assertThat(line.daysPaid()).isEqualTo(31);
    }

    @Test
    void raiseMidMonthSplitsByDays() {
        // 15 days at 120k and 16 days at 150k: 10000*15/31 + 12500*16/31
        PayLine line = ProrationCalculator.calculate(List.of(
                new Slice(new BigDecimal("120000"), LocalDate.of(2026, 1, 1), LocalDate.of(2027, 3, 16)),
                new Slice(new BigDecimal("150000"), LocalDate.of(2027, 3, 16), OPEN)), MARCH);
        assertThat(line.grossPay()).isEqualByComparingTo("11290.32");
        assertThat(line.daysPaid()).isEqualTo(31);
    }

    @Test
    void hireMidMonthPaysOnlyDaysWorked() {
        PayLine line = ProrationCalculator.calculate(
                List.of(new Slice(new BigDecimal("62000"), LocalDate.of(2027, 3, 22), OPEN)), MARCH);
        // 10 days of 31: 62000/12*10/31
        assertThat(line.grossPay()).isEqualByComparingTo("1666.67");
        assertThat(line.daysPaid()).isEqualTo(10);
    }

    @Test
    void februaryInALeapYearHas29Days() {
        PayLine line = ProrationCalculator.calculate(
                List.of(new Slice(new BigDecimal("120000"), LocalDate.of(2028, 2, 15), OPEN)), YearMonth.of(2028, 2));
        assertThat(line.daysPaid()).isEqualTo(15);
        assertThat(line.grossPay()).isEqualByComparingTo("5172.41");
    }

    @Test
    void notHiredYetMeansNoPayslip() {
        assertThat(ProrationCalculator.calculate(
                List.of(new Slice(new BigDecimal("50000"), LocalDate.of(2027, 4, 1), OPEN)), MARCH)).isNull();
        assertThat(ProrationCalculator.calculate(List.of(), MARCH)).isNull();
    }
}
