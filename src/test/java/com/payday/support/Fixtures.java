package com.payday.support;

import com.payday.employee.EmployeeDtos.CreateEmployeeRequest;
import com.payday.employee.EmployeeDtos.EmployeeView;
import com.payday.employee.EmployeeService;
import com.payday.tenant.Tenant;
import com.payday.tenant.TenantContext;
import com.payday.tenant.TenantRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** small helpers for setting up tenants and employees in tests */
@Component
public class Fixtures {

    private final TenantRepository tenants;
    private final EmployeeService employees;

    public Fixtures(TenantRepository tenants, EmployeeService employees) {
        this.tenants = tenants;
        this.employees = employees;
    }

    public long newTenant() {
        return tenants.save(new Tenant("tenant-" + UUID.randomUUID())).getId();
    }

    public EmployeeView hire(long tenantId, String first, String last, LocalDate hireDate, String salary) {
        return hire(tenantId, first, last, hireDate, salary, null);
    }

    public EmployeeView hire(long tenantId, String first, String last, LocalDate hireDate, String salary,
                             Long managerId) {
        String number = "E" + UUID.randomUUID().toString().substring(0, 8);
        return TenantContext.callAs(tenantId, () -> employees.create(new CreateEmployeeRequest(
                number, first, last, (first + "." + last + "@example.com").toLowerCase(), managerId,
                hireDate, "Engineer", "Engineering", new BigDecimal(salary))));
    }
}
