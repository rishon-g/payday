package com.payday.pto;

import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.EmployeeRepository;
import com.payday.pto.PtoDtos.AccrualResult;
import com.payday.pto.PtoDtos.EntryView;
import com.payday.pto.PtoDtos.PtoBalance;
import com.payday.pto.PtoDtos.UsageRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PtoService {

    /** 1.25 days a month = 15 days a year */
    public static final BigDecimal MONTHLY_ACCRUAL = new BigDecimal("1.25");

    // mysql DATE stops at year 9999, LocalDate.MAX blows up the query
    private static final LocalDate ALL_TIME = LocalDate.of(9999, 12, 31);

    private final PtoRepository ledger;
    private final EmployeeRepository employees;
    private final Clock clock;

    public PtoService(PtoRepository ledger, EmployeeRepository employees, Clock clock) {
        this.ledger = ledger;
        this.employees = employees;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PtoBalance balance(long employeeId, LocalDate asOf) {
        requireEmployee(employeeId);
        LocalDate day = asOf != null ? asOf : LocalDate.now(clock);
        return computeBalance(employeeId, day);
    }

    @Transactional(readOnly = true)
    public List<EntryView> entries(long employeeId) {
        requireEmployee(employeeId);
        return ledger.findByEmployeeIdOrderByEntryDateAscIdAsc(employeeId).stream().map(EntryView::of).toList();
    }

    /**
     * books time off. the employee row is locked so two requests can't both see
     * the same balance and overdraw it.
     */
    @Transactional
    public PtoBalance recordUsage(long employeeId, UsageRequest req) {
        employees.findScopedByIdForUpdate(employeeId).orElseThrow(() -> NotFoundException.employee(employeeId));
        // check against everything on the books, including accruals after the usage date
        PtoBalance current = computeBalance(employeeId, ALL_TIME);
        if (req.days().compareTo(current.balance()) > 0) {
            throw new BusinessRuleException("INSUFFICIENT_PTO",
                    "requested " + req.days() + " days but only " + current.balance() + " are available");
        }
        ledger.save(new PtoEntry(employeeId, req.date(), PtoEntry.Type.USAGE, req.days().negate(), req.note(), null));
        return computeBalance(employeeId, ALL_TIME);
    }

    /** adds this month's accrual for everyone who doesn't have it. safe to rerun */
    @Transactional
    public AccrualResult accrue(YearMonth month) {
        String key = sourceKey(month);
        LocalDate monthEnd = month.atEndOfMonth();
        List<Long> missing = ledger.employeesMissingAccrual(monthEnd, key);
        List<PtoEntry> entries = missing.stream()
                .map(id -> new PtoEntry(id, monthEnd, PtoEntry.Type.ACCRUAL, MONTHLY_ACCRUAL,
                        "monthly accrual " + month, key))
                .toList();
        ledger.saveAll(entries);
        return new AccrualResult(month, entries.size());
    }

    public static String sourceKey(YearMonth month) {
        return "ACCRUAL:" + month;
    }

    private PtoBalance computeBalance(long employeeId, LocalDate day) {
        BigDecimal accrued = BigDecimal.ZERO;
        BigDecimal used = BigDecimal.ZERO;
        BigDecimal adjusted = BigDecimal.ZERO;
        for (PtoRepository.TypeTotal t : ledger.totalsByType(employeeId, day)) {
            switch (t.getType()) {
                case ACCRUAL -> accrued = t.getTotal();
                case USAGE -> used = t.getTotal().negate();
                case ADJUSTMENT -> adjusted = t.getTotal();
            }
        }
        BigDecimal balance = accrued.subtract(used).add(adjusted);
        return new PtoBalance(employeeId, day.equals(ALL_TIME) ? null : day, accrued, used, adjusted, balance);
    }

    private void requireEmployee(long id) {
        employees.findScopedById(id).orElseThrow(() -> NotFoundException.employee(id));
    }
}
