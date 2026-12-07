package com.payday.payroll;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PayrollRunRepository extends JpaRepository<PayrollRun, Long> {

    @Query("select r from PayrollRun r where r.id = :id")
    Optional<PayrollRun> findScopedById(@Param("id") Long id);

    Optional<PayrollRun> findByPeriod(String period);

    Optional<PayrollRun> findByIdempotencyKey(String key);

    List<PayrollRun> findAllByOrderByPeriodDesc(Limit limit);
}
