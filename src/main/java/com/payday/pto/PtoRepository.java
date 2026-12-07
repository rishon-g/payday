package com.payday.pto;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PtoRepository extends JpaRepository<PtoEntry, Long> {

    interface TypeTotal {
        PtoEntry.Type getType();

        java.math.BigDecimal getTotal();
    }

    @Query("""
            select p.entryType as type, sum(p.days) as total from PtoEntry p
            where p.employeeId = :employeeId and p.entryDate <= :asOf
            group by p.entryType
            """)
    List<TypeTotal> totalsByType(@Param("employeeId") Long employeeId, @Param("asOf") LocalDate asOf);

    List<PtoEntry> findByEmployeeIdOrderByEntryDateAscIdAsc(Long employeeId);

    /** employees hired by monthEnd that don't have this month's accrual yet */
    @Query("""
            select e.id from Employee e
            where e.hireDate <= :monthEnd
              and not exists (select 1 from PtoEntry p where p.employeeId = e.id and p.sourceKey = :sourceKey)
            order by e.id
            """)
    List<Long> employeesMissingAccrual(@Param("monthEnd") LocalDate monthEnd, @Param("sourceKey") String sourceKey);
}
