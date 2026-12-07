package com.payday.payroll;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PayslipRepository extends JpaRepository<Payslip, Long> {

    Optional<Payslip> findByEmployeeIdAndPeriod(Long employeeId, String period);

    @Query("""
            select new com.payday.payroll.PayrollDtos$PayslipView(
                p.id, e.id, e.employeeNumber, e.firstName, e.lastName, p.period, p.grossPay, p.daysPaid)
            from Payslip p join Employee e on e.id = p.employeeId
            where p.payrollRunId = :runId
            order by e.lastName, e.firstName
            """)
    List<PayrollDtos.PayslipView> findViewsByRun(@Param("runId") Long runId, Limit limit);

    @Modifying
    @Query("delete from Payslip p where p.payrollRunId = :runId")
    int deleteByRun(@Param("runId") Long runId);
}
