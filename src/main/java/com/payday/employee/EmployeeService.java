package com.payday.employee;

import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.EmployeeDtos.ChangeRequest;
import com.payday.employee.EmployeeDtos.CreateEmployeeRequest;
import com.payday.employee.EmployeeDtos.EmployeeSummary;
import com.payday.employee.EmployeeDtos.EmployeeView;
import com.payday.employee.EmployeeDtos.VersionView;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmployeeService {

    private final EmployeeRepository employees;
    private final EmployeeVersionRepository versions;
    private final Clock clock;

    public EmployeeService(EmployeeRepository employees, EmployeeVersionRepository versions, Clock clock) {
        this.employees = employees;
        this.versions = versions;
        this.clock = clock;
    }

    @Transactional
    public EmployeeView create(CreateEmployeeRequest req) {
        if (req.managerId() != null) {
            // also checks the manager is in the same tenant, the filter hides others
            employees.findScopedById(req.managerId())
                    .orElseThrow(() -> new BusinessRuleException("UNKNOWN_MANAGER",
                            "manager " + req.managerId() + " not found"));
        }
        Employee e = employees.save(new Employee(req.employeeNumber(), req.firstName(), req.lastName(),
                req.email(), req.managerId(), req.hireDate()));
        EmployeeVersion v = versions.save(new EmployeeVersion(e.getId(), req.title(), req.department(),
                req.annualSalary(), req.hireDate()));
        return EmployeeView.of(e, v, req.hireDate());
    }

    @Transactional(readOnly = true)
    public EmployeeView getAsOf(long id, LocalDate asOf) {
        LocalDate day = asOf != null ? asOf : LocalDate.now(clock);
        Employee e = find(id);
        EmployeeVersion v = versions.findAsOf(id, day).orElse(null);
        return EmployeeView.of(e, v, day);
    }

    @Transactional(readOnly = true)
    public List<VersionView> history(long id) {
        find(id);
        return versions.findByEmployeeIdOrderByValidFromAsc(id).stream().map(VersionView::of).toList();
    }

    @Transactional(readOnly = true)
    public List<EmployeeSummary> search(String q, int limit) {
        return employees.search(q.trim(), Limit.of(limit)).stream().map(EmployeeSummary::of).toList();
    }

    @Transactional(readOnly = true)
    public List<EmployeeSummary> directReports(long managerId) {
        find(managerId);
        return employees.findByManagerIdOrderByLastNameAscFirstNameAsc(managerId).stream()
                .map(EmployeeSummary::of).toList();
    }

    /**
     * closes the version active on the change date and inserts a new one. the
     * employee row is locked first so two changes for one person can't interleave.
     */
    @Transactional
    public EmployeeView applyChange(long id, ChangeRequest req) {
        Employee e = employees.findScopedByIdForUpdate(id).orElseThrow(() -> NotFoundException.employee(id));
        List<EmployeeVersion> all = versions.findByEmployeeIdOrderByValidFromAsc(id);
        List<VersionTimeline.Span> spans = all.stream()
                .map(v -> new VersionTimeline.Span(v.getValidFrom(), v.getValidTo())).toList();

        EmployeeVersion current = all.get(VersionTimeline.versionToClose(spans, req.effectiveDate()));
        EmployeeVersion next = new EmployeeVersion(id,
                req.title() != null ? req.title() : current.getTitle(),
                req.department() != null ? req.department() : current.getDepartment(),
                req.annualSalary() != null ? req.annualSalary() : current.getAnnualSalary(),
                req.effectiveDate());
        current.closeOn(req.effectiveDate());

        // double check before writing, the db can't enforce this one for us
        List<VersionTimeline.Span> after = new ArrayList<>();
        for (EmployeeVersion v : all) {
            after.add(new VersionTimeline.Span(v.getValidFrom(), v.getValidTo()));
        }
        after.add(new VersionTimeline.Span(next.getValidFrom(), next.getValidTo()));
        VersionTimeline.assertNoOverlap(after);

        versions.saveAndFlush(current);
        versions.save(next);
        return EmployeeView.of(e, next, req.effectiveDate());
    }

    Employee find(long id) {
        return employees.findScopedById(id).orElseThrow(() -> NotFoundException.employee(id));
    }
}
