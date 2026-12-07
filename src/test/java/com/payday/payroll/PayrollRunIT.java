package com.payday.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import com.payday.employee.EmployeeDtos.ChangeRequest;
import com.payday.employee.EmployeeService;
import com.payday.payroll.PayrollDtos.RunOutcome;
import com.payday.support.Api;
import com.payday.support.Fixtures;
import com.payday.support.MySqlIT;
import com.payday.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class PayrollRunIT extends MySqlIT {

    @Autowired TestRestTemplate rest;
    @Autowired Fixtures fixtures;
    @Autowired EmployeeService employees;
    @Autowired PayrollService payroll;
    @Autowired JdbcTemplate jdbc;

    long tenant;
    Api api;
    long mayaId;

    @BeforeEach
    void setUp() {
        tenant = fixtures.newTenant();
        api = new Api(rest, tenant);
        mayaId = fixtures.hire(tenant, "Maya", "Patel", LocalDate.of(2026, 1, 1), "120000").id();
        fixtures.hire(tenant, "Sam", "Lee", LocalDate.of(2027, 3, 22), "62000");
        fixtures.hire(tenant, "Future", "Hire", LocalDate.of(2027, 5, 1), "80000");
        TenantContext.runAs(tenant, () -> employees.applyChange(mayaId,
                new ChangeRequest(LocalDate.of(2027, 3, 16), null, null, new BigDecimal("150000"))));
    }

    @Test
    void runPaysProratedAmountsAndSkipsFutureHires() {
        ResponseEntity<Map> res = api.post("/api/payroll-runs", Map.of("period", "2027-03"));
        assertThat(res.getStatusCode().value()).isEqualTo(201);
        assertThat(res.getBody().get("status")).isEqualTo("COMPLETED");
        assertThat(res.getBody().get("employeeCount")).isEqualTo(2);
        // 11290.32 for maya + 1666.67 for sam
        assertThat(new BigDecimal(res.getBody().get("totalGross").toString())).isEqualByComparingTo("12956.99");

        Map slip = api.get("/api/employees/" + mayaId + "/payslips/2027-03").getBody();
        assertThat(new BigDecimal(slip.get("grossPay").toString())).isEqualByComparingTo("11290.32");
        assertThat(api.getList("/api/payroll-runs/" + res.getBody().get("id") + "/payslips").getBody()).hasSize(2);
    }

    @Test
    void secondRunForSamePeriodReturnsTheFirst() {
        ResponseEntity<Map> first = api.post("/api/payroll-runs", Map.of("period", "2027-03"), "key-1");
        ResponseEntity<Map> again = api.post("/api/payroll-runs", Map.of("period", "2027-03"), "key-1");
        ResponseEntity<Map> noKey = api.post("/api/payroll-runs", Map.of("period", "2027-03"));
        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(again.getStatusCode().value()).isEqualTo(200);
        assertThat(noKey.getStatusCode().value()).isEqualTo(200);
        assertThat(again.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(payslipCount()).isEqualTo(2);
    }

    @Test
    void reusingAKeyForAnotherPeriodIs422() {
        api.post("/api/payroll-runs", Map.of("period", "2027-03"), "key-2");
        ResponseEntity<Map> res = api.post("/api/payroll-runs", Map.of("period", "2027-04"), "key-2");
        assertThat(res.getStatusCode().value()).isEqualTo(422);
        assertThat(res.getBody().get("code")).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void concurrentRunsOnlyPayOnce() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<RunOutcome>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<RunOutcome> call = () -> {
                go.await();
                return TenantContext.callAs(tenant, () -> payroll.run(YearMonth.of(2027, 3), null));
            };
            results.add(pool.submit(call));
        }
        go.countDown();
        int created = 0;
        Long runId = null;
        for (Future<RunOutcome> f : results) {
            RunOutcome o = f.get();
            created += o.created() ? 1 : 0;
            runId = runId == null ? o.run().id() : runId;
            assertThat(o.run().id()).isEqualTo(runId);
        }
        pool.shutdown();
        assertThat(created).isEqualTo(1);
        assertThat(payslipCount()).isEqualTo(2);
    }

    @Test
    void otherTenantCannotSeeRunsOrPayslips() {
        Object runId = api.post("/api/payroll-runs", Map.of("period", "2027-03")).getBody().get("id");
        Api other = new Api(rest, fixtures.newTenant());
        assertThat(other.get("/api/payroll-runs/" + runId).getStatusCode().value()).isEqualTo(404);
        assertThat(other.get("/api/employees/" + mayaId + "/payslips/2027-03").getStatusCode().value()).isEqualTo(404);
        assertThat(other.getList("/api/payroll-runs").getBody()).isEmpty();
    }

    private int payslipCount() {
        return jdbc.queryForObject("select count(*) from payslips where tenant_id = ?", Integer.class, tenant);
    }
}
