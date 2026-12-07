package com.payday.employee;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * note: hibernate filters don't apply to EntityManager.find, so plain findById
 * would skip the tenant check. use findScopedById for anything tenant facing.
 */
public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findScopedById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id")
    Optional<Employee> findScopedByIdForUpdate(@Param("id") Long id);

    List<Employee> findByManagerIdOrderByLastNameAscFirstNameAsc(Long managerId);

    @Query("""
            select e from Employee e
            where lower(concat(e.firstName, ' ', e.lastName)) like lower(concat('%', :q, '%'))
               or lower(e.employeeNumber) = lower(:q)
            order by e.lastName, e.firstName
            """)
    List<Employee> search(@Param("q") String q, Limit limit);

    List<Employee> findByIdGreaterThanOrderByIdAsc(Long afterId, Limit limit);
}
