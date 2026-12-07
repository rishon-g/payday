package com.payday.employee;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmployeeVersionRepository extends JpaRepository<EmployeeVersion, Long> {

    List<EmployeeVersion> findByEmployeeIdOrderByValidFromAsc(Long employeeId);

    /** point in time lookup, ranges never overlap so this is 0 or 1 rows */
    @Query("""
            select v from EmployeeVersion v
            where v.employeeId = :employeeId and v.validFrom <= :day and v.validTo > :day
            """)
    Optional<EmployeeVersion> findAsOf(@Param("employeeId") Long employeeId, @Param("day") LocalDate day);

    /** every version that touches [start, endExclusive) */
    @Query("""
            select v from EmployeeVersion v
            where v.employeeId = :employeeId and v.validFrom < :endExclusive and v.validTo > :start
            order by v.validFrom
            """)
    List<EmployeeVersion> findOverlapping(@Param("employeeId") Long employeeId,
                                          @Param("start") LocalDate start,
                                          @Param("endExclusive") LocalDate endExclusive);

    /** same as findOverlapping but for a whole page of employees in one query */
    @Query("""
            select v from EmployeeVersion v
            where v.employeeId in :employeeIds and v.validFrom < :endExclusive and v.validTo > :start
            order by v.employeeId, v.validFrom
            """)
    List<EmployeeVersion> findOverlappingForEmployees(@Param("employeeIds") List<Long> employeeIds,
                                                      @Param("start") LocalDate start,
                                                      @Param("endExclusive") LocalDate endExclusive);
}
