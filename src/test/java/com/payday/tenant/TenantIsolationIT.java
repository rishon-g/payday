package com.payday.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.EmployeeDtos.EmployeeView;
import com.payday.employee.EmployeeRepository;
import com.payday.employee.EmployeeService;
import com.payday.support.Fixtures;
import com.payday.support.MySqlIT;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class TenantIsolationIT extends MySqlIT {

    @Autowired Fixtures fixtures;
    @Autowired EmployeeService service;
    @Autowired EmployeeRepository repo;
    @Autowired TransactionTemplate tx;

    long acme;
    long globex;
    EmployeeView maya;

    @BeforeEach
    void setUp() {
        acme = fixtures.newTenant();
        globex = fixtures.newTenant();
        maya = fixtures.hire(acme, "Maya", "Patel", LocalDate.of(2026, 1, 5), "90000");
    }

    @Test
    void ownerTenantCanReadItsEmployee() {
        EmployeeView found = TenantContext.callAs(acme, () -> service.getAsOf(maya.id(), null));
        assertThat(found.firstName()).isEqualTo("Maya");
    }

    @Test
    void otherTenantGetsNotFound() {
        assertThatThrownBy(() -> TenantContext.callAs(globex, () -> service.getAsOf(maya.id(), null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void searchAndHistoryAreScopedToo() {
        assertThat(TenantContext.callAs(globex, () -> service.search("Maya", 10))).isEmpty();
        assertThatThrownBy(() -> TenantContext.callAs(globex, () -> service.history(maya.id())))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void cannotPickAManagerFromAnotherTenant() {
        assertThatThrownBy(() -> fixtures.hire(globex, "Ivan", "Ng", LocalDate.of(2026, 2, 1), "70000", maya.id()))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("UNKNOWN_MANAGER");
    }

    @Test
    void plainFindByIdSkipsTheFilterWhichIsWhyTheServicesNeverUseIt() {
        // hibernate filters only apply to queries, not EntityManager.find. this test
        // pins that behaviour down so nobody "simplifies" findScopedById away
        boolean viaFind = TenantContext.callAs(globex, () -> tx.execute(s -> repo.findById(maya.id()).isPresent()));
        boolean viaQuery = TenantContext.callAs(globex, () -> tx.execute(s -> repo.findScopedById(maya.id()).isPresent()));
        assertThat(viaFind).isTrue();
        assertThat(viaQuery).isFalse();
    }

    @Test
    void contextIsRequiredToInsert() {
        assertThatThrownBy(() -> service.create(null)).isInstanceOf(Exception.class);
        assertThat(TenantContext.current()).isEmpty();
    }
}
