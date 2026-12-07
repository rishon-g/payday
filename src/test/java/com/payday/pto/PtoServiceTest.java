package com.payday.pto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.Employee;
import com.payday.employee.EmployeeRepository;
import com.payday.pto.PtoDtos.UsageRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PtoServiceTest {

    PtoRepository ledger = mock(PtoRepository.class);
    EmployeeRepository employees = mock(EmployeeRepository.class);
    PtoService service = new PtoService(ledger, employees,
            Clock.fixed(Instant.parse("2027-03-10T00:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void employeeExists() {
        Employee e = mock(Employee.class);
        when(employees.findScopedById(1L)).thenReturn(Optional.of(e));
        when(employees.findScopedByIdForUpdate(1L)).thenReturn(Optional.of(e));
    }

    private static PtoRepository.TypeTotal total(PtoEntry.Type type, String days) {
        return new PtoRepository.TypeTotal() {
            public PtoEntry.Type getType() {
                return type;
            }

            public BigDecimal getTotal() {
                return new BigDecimal(days);
            }
        };
    }

    @Test
    void balanceIsAccruedMinusUsedPlusAdjustments() {
        when(ledger.totalsByType(eq(1L), any())).thenReturn(List.of(
                total(PtoEntry.Type.ACCRUAL, "15.00"),
                total(PtoEntry.Type.USAGE, "-4.00"),
                total(PtoEntry.Type.ADJUSTMENT, "2.50")));
        PtoDtos.PtoBalance b = service.balance(1L, null);
        assertThat(b.balance()).isEqualByComparingTo("13.50");
        assertThat(b.used()).isEqualByComparingTo("4.00");
        // no date given means today from the clock
        assertThat(b.asOf()).isEqualTo(LocalDate.of(2027, 3, 10));
    }

    @Test
    void emptyLedgerIsZero() {
        when(ledger.totalsByType(eq(1L), any())).thenReturn(List.of());
        assertThat(service.balance(1L, LocalDate.of(2027, 1, 1)).balance()).isEqualByComparingTo("0");
    }

    @Test
    void usageOverBalanceIsRejectedAndNothingIsSaved() {
        when(ledger.totalsByType(eq(1L), any())).thenReturn(List.of(total(PtoEntry.Type.ACCRUAL, "1.25")));
        assertThatThrownBy(() -> service.recordUsage(1L,
                new UsageRequest(LocalDate.of(2027, 3, 1), new BigDecimal("2"), null)))
                .isInstanceOf(BusinessRuleException.class);
        verify(ledger, never()).save(any());
    }

    @Test
    void usageIsStoredAsNegativeDays() {
        when(ledger.totalsByType(eq(1L), any())).thenReturn(List.of(total(PtoEntry.Type.ACCRUAL, "5")));
        service.recordUsage(1L, new UsageRequest(LocalDate.of(2027, 3, 1), new BigDecimal("2"), "trip"));
        ArgumentCaptor<PtoEntry> saved = ArgumentCaptor.forClass(PtoEntry.class);
        verify(ledger).save(saved.capture());
        assertThat(saved.getValue().getDays()).isEqualByComparingTo("-2");
        assertThat(saved.getValue().getEntryType()).isEqualTo(PtoEntry.Type.USAGE);
    }

    @Test
    void accrualOnlyAddsMissingEmployeesOnMonthEnd() {
        when(ledger.employeesMissingAccrual(LocalDate.of(2027, 2, 28), "ACCRUAL:2027-02")).thenReturn(List.of(4L, 9L));
        PtoDtos.AccrualResult r = service.accrue(YearMonth.of(2027, 2));
        assertThat(r.entriesCreated()).isEqualTo(2);
        ArgumentCaptor<List<PtoEntry>> saved = ArgumentCaptor.captor();
        verify(ledger).saveAll(saved.capture());
        assertThat(saved.getValue()).allSatisfy(e -> {
            assertThat(e.getDays()).isEqualByComparingTo("1.25");
            assertThat(e.getEntryDate()).isEqualTo(LocalDate.of(2027, 2, 28));
        });
    }

    @Test
    void unknownEmployeeIsNotFound() {
        when(employees.findScopedById(anyLong())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.balance(2L, null)).isInstanceOf(NotFoundException.class);
    }
}
