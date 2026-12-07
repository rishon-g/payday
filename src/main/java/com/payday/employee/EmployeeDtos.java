package com.payday.employee;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public final class EmployeeDtos {

    private EmployeeDtos() {
    }

    public record CreateEmployeeRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{1,20}") String employeeNumber,
            @NotBlank @Size(max = 80) String firstName,
            @NotBlank @Size(max = 80) String lastName,
            @NotBlank @Email @Size(max = 160) String email,
            Long managerId,
            @NotNull LocalDate hireDate,
            @NotBlank @Size(max = 120) String title,
            @NotBlank @Size(max = 80) String department,
            @NotNull @DecimalMin("0.00") BigDecimal annualSalary) {
    }

    /** fields left null keep their current value */
    public record ChangeRequest(
            @NotNull LocalDate effectiveDate,
            @Size(max = 120) String title,
            @Size(max = 80) String department,
            @DecimalMin("0.00") BigDecimal annualSalary) {
    }

    /** an employee as they looked on asOf */
    public record EmployeeView(
            Long id,
            String employeeNumber,
            String firstName,
            String lastName,
            String email,
            Long managerId,
            LocalDate hireDate,
            LocalDate asOf,
            String title,
            String department,
            BigDecimal annualSalary,
            LocalDate validFrom,
            LocalDate validTo) {

        static EmployeeView of(Employee e, EmployeeVersion v, LocalDate asOf) {
            return new EmployeeView(e.getId(), e.getEmployeeNumber(), e.getFirstName(), e.getLastName(),
                    e.getEmail(), e.getManagerId(), e.getHireDate(), asOf,
                    v == null ? null : v.getTitle(),
                    v == null ? null : v.getDepartment(),
                    v == null ? null : v.getAnnualSalary(),
                    v == null ? null : v.getValidFrom(),
                    v == null ? null : v.getValidTo());
        }
    }

    public record VersionView(Long id, String title, String department, BigDecimal annualSalary,
                              LocalDate validFrom, LocalDate validTo) {
        static VersionView of(EmployeeVersion v) {
            return new VersionView(v.getId(), v.getTitle(), v.getDepartment(), v.getAnnualSalary(),
                    v.getValidFrom(), v.getValidTo());
        }
    }

    public record EmployeeSummary(Long id, String employeeNumber, String firstName, String lastName,
                                  String email, Long managerId) {
        static EmployeeSummary of(Employee e) {
            return new EmployeeSummary(e.getId(), e.getEmployeeNumber(), e.getFirstName(), e.getLastName(),
                    e.getEmail(), e.getManagerId());
        }
    }
}
