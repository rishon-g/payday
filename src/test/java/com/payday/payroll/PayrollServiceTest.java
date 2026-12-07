package com.payday.payroll;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.payday.common.BusinessRuleException;
import com.payday.employee.EmployeeRepository;
import com.payday.employee.EmployeeVersionRepository;
import com.payday.payroll.PayrollDtos.RunOutcome;
import com.payday.tenant.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** idempotency rules without a database. the real race is covered in PayrollRunIT */
class PayrollServiceTest {

    PayrollRunRepository runs = mock(PayrollRunRepository.class);
    PayslipRepository payslips = mock(PayslipRepository.class);
    EmployeeRepository employees = mock(EmployeeRepository.class);
    PayrollService service = new PayrollService(runs, payslips, employees, mock(EmployeeVersionRepository.class),
            mock(PlatformTransactionManager.class), mock(JdbcTemplate.class), Clock.systemUTC());

    static final YearMonth MARCH = YearMonth.of(2027, 3);

    @BeforeEach
    void tenant() {
        TenantContext.set(1L);
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private static PayrollRun completed(YearMonth period, String key) {
        PayrollRun run = new PayrollRun(period, key, Instant.now());
        run.complete(3, java.math.BigDecimal.TEN, Instant.now());
        return run;
    }

    @Test
    void existingRunForThePeriodIsReturnedWithoutPayingAgain() {
        when(runs.findByPeriod("2027-03")).thenReturn(Optional.of(completed(MARCH, null)));
        RunOutcome outcome = service.run(MARCH, null);
        assertThat(outcome.created()).isFalse();
        assertThat(outcome.run().employeeCount()).isEqualTo(3);
        verify(runs, never()).saveAndFlush(any());
    }

    @Test
    void sameKeySamePeriodReturnsTheEarlierRun() {
        when(runs.findByIdempotencyKey("k1")).thenReturn(Optional.of(completed(MARCH, "k1")));
        assertThat(service.run(MARCH, "k1").created()).isFalse();
    }

    @Test
    void sameKeyDifferentPeriodIsRejected() {
        when(runs.findByIdempotencyKey("k1")).thenReturn(Optional.of(completed(MARCH, "k1")));
        assertThatThrownBy(() -> service.run(MARCH.plusMonths(1), "k1"))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void losingTheInsertRaceReturnsTheWinner() {
        when(runs.findByPeriod("2027-03"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(completed(MARCH, null)));
        when(runs.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_runs_period"));
        RunOutcome outcome = service.run(MARCH, null);
        assertThat(outcome.created()).isFalse();
        assertThat(outcome.run().status()).isEqualTo(PayrollRun.Status.COMPLETED);
    }

    @Test
    void needsATenant() {
        TenantContext.clear();
        assertThatThrownBy(() -> service.run(MARCH, null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void runStateMachine() {
        PayrollRun run = new PayrollRun(MARCH, null, Instant.now());
        assertThatThrownBy(() -> run.restart(Instant.now())).isInstanceOf(IllegalStateException.class);
        run.fail();
        run.restart(Instant.now());
        assertThat(run.getStatus()).isEqualTo(PayrollRun.Status.RUNNING);
        run.complete(1, java.math.BigDecimal.ONE, Instant.now());
        assertThatThrownBy(() -> run.complete(1, java.math.BigDecimal.ONE, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
    }
}
