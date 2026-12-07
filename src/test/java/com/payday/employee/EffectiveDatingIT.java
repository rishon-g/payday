package com.payday.employee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payday.common.BusinessRuleException;
import com.payday.employee.EmployeeDtos.ChangeRequest;
import com.payday.employee.EmployeeDtos.EmployeeView;
import com.payday.employee.EmployeeDtos.VersionView;
import com.payday.support.Fixtures;
import com.payday.support.MySqlIT;
import com.payday.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class EffectiveDatingIT extends MySqlIT {

    @Autowired Fixtures fixtures;
    @Autowired EmployeeService service;

    long tenant;
    long mayaId;

    @BeforeEach
    void setUp() {
        tenant = fixtures.newTenant();
        mayaId = fixtures.hire(tenant, "Maya", "Patel", LocalDate.of(2026, 1, 1), "90000").id();
        TenantContext.runAs(tenant, () -> service.applyChange(mayaId, new ChangeRequest(
                LocalDate.of(2026, 3, 16), "Senior Engineer", null, new BigDecimal("105000"))));
    }

    @Test
    void pointInTimeReadsPickTheRightVersion() {
        EmployeeView before = TenantContext.callAs(tenant, () -> service.getAsOf(mayaId, LocalDate.of(2026, 3, 15)));
        EmployeeView after = TenantContext.callAs(tenant, () -> service.getAsOf(mayaId, LocalDate.of(2026, 3, 16)));
        assertThat(before.title()).isEqualTo("Engineer");
        assertThat(before.annualSalary()).isEqualByComparingTo("90000");
        assertThat(after.title()).isEqualTo("Senior Engineer");
        assertThat(after.annualSalary()).isEqualByComparingTo("105000");
        assertThat(after.department()).isEqualTo("Engineering");
    }

    @Test
    void oldVersionIsClosedNotOverwritten() {
        List<VersionView> history = TenantContext.callAs(tenant, () -> service.history(mayaId));
        assertThat(history).hasSize(2);
        assertThat(history.get(0).validTo()).isEqualTo(LocalDate.of(2026, 3, 16));
        assertThat(history.get(1).validTo()).isEqualTo(EmployeeVersion.OPEN_END);
    }

    @Test
    void beforeHireThereIsNoVersion() {
        EmployeeView v = TenantContext.callAs(tenant, () -> service.getAsOf(mayaId, LocalDate.of(2025, 12, 31)));
        assertThat(v.title()).isNull();
    }

    @Test
    void sameDayChangeIsRejected() {
        assertThatThrownBy(() -> TenantContext.runAs(tenant, () -> service.applyChange(mayaId,
                new ChangeRequest(LocalDate.of(2026, 3, 16), "Lead", null, null))))
                .isInstanceOf(BusinessRuleException.class);
    }
}
