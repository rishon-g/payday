package com.payday.payroll;

import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.Employee;
import com.payday.employee.EmployeeRepository;
import com.payday.employee.EmployeeVersion;
import com.payday.employee.EmployeeVersionRepository;
import com.payday.payroll.PayrollDtos.PayslipView;
import com.payday.payroll.PayrollDtos.RunOutcome;
import com.payday.payroll.PayrollDtos.RunView;
import com.payday.payroll.ProrationCalculator.PayLine;
import com.payday.payroll.ProrationCalculator.Slice;
import com.payday.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * runs payroll for one tenant and one month. a second call for the same month
 * hands back the first run instead of paying people twice.
 */
@Service
public class PayrollService {

    static final int PAGE_SIZE = 500;
    private static final String INSERT_PAYSLIP = "insert into payslips "
            + "(tenant_id, payroll_run_id, employee_id, period, gross_pay, days_paid) values (?, ?, ?, ?, ?, ?)";

    private final PayrollRunRepository runs;
    private final PayslipRepository payslips;
    private final EmployeeRepository employees;
    private final EmployeeVersionRepository versions;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public PayrollService(PayrollRunRepository runs, PayslipRepository payslips, EmployeeRepository employees,
                          EmployeeVersionRepository versions, PlatformTransactionManager txManager,
                          JdbcTemplate jdbc, Clock clock) {
        this.runs = runs;
        this.payslips = payslips;
        this.employees = employees;
        this.versions = versions;
        this.tx = new TransactionTemplate(txManager);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public RunOutcome run(YearMonth period, String idempotencyKey) {
        TenantContext.require();
        if (idempotencyKey != null) {
            Optional<PayrollRun> byKey = read(() -> runs.findByIdempotencyKey(idempotencyKey));
            if (byKey.isPresent()) {
                return existing(checkKeyMatches(byKey.get(), period));
            }
        }
        Optional<PayrollRun> byPeriod = read(() -> runs.findByPeriod(period.toString()));
        if (byPeriod.isPresent()) {
            return existing(byPeriod.get());
        }

        Long runId;
        try {
            // the unique key on (tenant_id, period) lets only one insert through
            runId = tx.execute(s -> runs.saveAndFlush(new PayrollRun(period, idempotencyKey, now())).getId());
        } catch (DataIntegrityViolationException lostTheRace) {
            Optional<PayrollRun> winner = read(() -> runs.findByPeriod(period.toString()));
            if (winner.isPresent()) {
                return new RunOutcome(RunView.of(winner.get()), false);
            }
            // only other unique key is the idempotency key, so it was used for another period
            throw keyReused(idempotencyKey);
        }
        return new RunOutcome(process(runId, period), true);
    }

    public RunView get(long runId) {
        return read(() -> runs.findScopedById(runId)).map(RunView::of)
                .orElseThrow(() -> new NotFoundException("payroll run " + runId + " not found"));
    }

    public List<RunView> list(int limit) {
        return read(() -> runs.findAllByOrderByPeriodDesc(Limit.of(limit))).stream().map(RunView::of).toList();
    }

    public List<PayslipView> payslips(long runId, int limit) {
        get(runId);
        return read(() -> payslips.findViewsByRun(runId, Limit.of(limit)));
    }

    public PayslipView payslipFor(long employeeId, YearMonth period) {
        return read(() -> {
            Employee e = employees.findScopedById(employeeId).orElseThrow(() -> NotFoundException.employee(employeeId));
            Payslip p = payslips.findByEmployeeIdAndPeriod(employeeId, period.toString())
                    .orElseThrow(() -> new NotFoundException("no payslip for employee " + employeeId + " in " + period));
            return new PayslipView(p.getId(), e.getId(), e.getEmployeeNumber(), e.getFirstName(), e.getLastName(),
                    p.getPeriod(), p.getGrossPay(), p.getDaysPaid());
        });
    }

    private RunOutcome existing(PayrollRun run) {
        if (run.getStatus() != PayrollRun.Status.FAILED) {
            return new RunOutcome(RunView.of(run), false);
        }
        // a failed run gets retried. if two callers retry at once the @Version check
        // lets one of them restart it and the other just gets the current state back
        boolean claimed;
        try {
            claimed = Boolean.TRUE.equals(tx.execute(s -> {
                PayrollRun fresh = runs.findScopedById(run.getId()).orElseThrow();
                if (fresh.getStatus() != PayrollRun.Status.FAILED) {
                    return false;
                }
                fresh.restart(now());
                runs.saveAndFlush(fresh);
                return true;
            }));
        } catch (ObjectOptimisticLockingFailureException someoneElseWon) {
            claimed = false;
        }
        if (!claimed) {
            return new RunOutcome(get(run.getId()), false);
        }
        return new RunOutcome(process(run.getId(), run.getPeriod()), true);
    }

    private RunView process(long runId, YearMonth period) {
        try {
            return tx.execute(s -> {
                PayrollRun run = runs.findScopedById(runId).orElseThrow();
                payslips.deleteByRun(runId);
                Totals totals = payEveryone(runId, period);
                run.complete(totals.count, totals.gross, now());
                runs.saveAndFlush(run);
                return RunView.of(run);
            });
        } catch (RuntimeException e) {
            tx.executeWithoutResult(s -> runs.findScopedById(runId).ifPresent(r -> {
                r.fail();
                runs.save(r);
            }));
            throw e;
        }
    }

    /**
     * pays one page of employees at a time: one query for the page, one for all
     * their versions, one batched insert for the payslips. the old version did a
     * version query and an insert per employee.
     */
    private Totals payEveryone(long runId, YearMonth period) {
        long tenantId = TenantContext.require();
        LocalDate start = period.atDay(1);
        LocalDate endExclusive = period.plusMonths(1).atDay(1);
        Totals totals = new Totals();
        long afterId = 0;
        while (true) {
            List<Employee> page = employees.findByIdGreaterThanOrderByIdAsc(afterId, Limit.of(PAGE_SIZE));
            if (page.isEmpty()) {
                return totals;
            }
            List<Long> ids = page.stream().map(Employee::getId).toList();
            Map<Long, List<Slice>> slices = versions.findOverlappingForEmployees(ids, start, endExclusive).stream()
                    .collect(Collectors.groupingBy(EmployeeVersion::getEmployeeId, Collectors.mapping(
                            v -> new Slice(v.getAnnualSalary(), v.getValidFrom(), v.getValidTo()), Collectors.toList())));

            List<Object[]> rows = new ArrayList<>(page.size());
            for (Employee e : page) {
                PayLine line = ProrationCalculator.calculate(slices.getOrDefault(e.getId(), List.of()), period);
                if (line == null) {
                    continue;
                }
                // raw jdbc skips the hibernate filter, so tenant_id is passed in by hand
                rows.add(new Object[]{tenantId, runId, e.getId(), period.toString(), line.grossPay(), line.daysPaid()});
                totals.add(line.grossPay());
            }
            jdbc.batchUpdate(INSERT_PAYSLIP, rows);
            afterId = ids.get(ids.size() - 1);
        }
    }

    private PayrollRun checkKeyMatches(PayrollRun run, YearMonth period) {
        if (!run.getPeriod().equals(period)) {
            throw keyReused(run.getIdempotencyKey());
        }
        return run;
    }

    private static BusinessRuleException keyReused(String key) {
        return new BusinessRuleException("IDEMPOTENCY_KEY_REUSED",
                "idempotency key " + key + " was already used for a different period");
    }

    private <T> T read(Supplier<T> work) {
        return readTx.execute(s -> work.get());
    }

    private Instant now() {
        return clock.instant();
    }

    private static final class Totals {
        int count;
        BigDecimal gross = BigDecimal.ZERO;

        void add(BigDecimal pay) {
            count++;
            gross = gross.add(pay);
        }
    }
}
