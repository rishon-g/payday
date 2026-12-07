package com.payday.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.payday.employee.EmployeeService;
import com.payday.payroll.PayrollService;
import com.payday.pto.PtoService;
import com.payday.tenant.TenantContext;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * simple timing harness for the hot paths. calls the real service layer (so
 * hibernate + tenant filter + mysql) and prints p50/p95/p99 per operation.
 * run with --payday.bench.enabled=true --payday.bench.label=before
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "payday.bench.enabled", havingValue = "true")
public class Bench implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(Bench.class);

    record Target(long tenantId, long employeeId) {
    }

    private final JdbcTemplate jdbc;
    private final EmployeeService employees;
    private final PtoService pto;
    private final PayrollService payroll;
    private final String label;
    private final int iterations;
    private final Random rnd = new Random(1);

    public Bench(JdbcTemplate jdbc, EmployeeService employees, PtoService pto, PayrollService payroll,
                 @Value("${payday.bench.label:run}") String label,
                 @Value("${payday.bench.iterations:2000}") int iterations) {
        this.jdbc = jdbc;
        this.employees = employees;
        this.pto = pto;
        this.payroll = payroll;
        this.label = label;
        this.iterations = iterations;
    }

    @Override
    public void run(String... args) throws IOException {
        List<Target> targets = jdbc.query("select tenant_id, id from employees",
                (rs, i) -> new Target(rs.getLong(1), rs.getLong(2)));
        List<Target> managers = jdbc.query(
                "select distinct e.tenant_id, e.manager_id from employees e where e.manager_id is not null",
                (rs, i) -> new Target(rs.getLong(1), rs.getLong(2)));
        List<String> lastNames = jdbc.queryForList("select distinct last_name from employees", String.class);
        List<Long> tenants = jdbc.queryForList("select id from tenants order by id", Long.class);
        log.info("bench '{}': {} employees, {} tenants, {} iterations per op", label, targets.size(), tenants.size(), iterations);

        Map<String, Object> results = new LinkedHashMap<>();
        results.put("label", label);
        results.put("employees", targets.size());
        results.put("tenants", tenants.size());

        results.put("point_in_time_read", time(targets, t -> employees.getAsOf(t.employeeId(), randomDay())));
        results.put("pto_balance", time(targets, t -> pto.balance(t.employeeId(), randomDay())));
        results.put("direct_reports", time(managers, t -> employees.directReports(t.employeeId())));
        results.put("name_search", time(targets, t -> employees.search(lastNames.get(rnd.nextInt(lastNames.size())), 20)));

        // payroll: wipe runs first so every run does real work
        jdbc.update("delete from payslips");
        jdbc.update("delete from payroll_runs");
        long[] perTenant = new long[tenants.size()];
        long all0 = System.nanoTime();
        for (int i = 0; i < tenants.size(); i++) {
            long t0 = System.nanoTime();
            TenantContext.runAs(tenants.get(i), () -> payroll.run(YearMonth.of(2026, 6), null));
            perTenant[i] = System.nanoTime() - t0;
        }
        long allNanos = System.nanoTime() - all0;
        Integer slips = jdbc.queryForObject("select count(*) from payslips", Integer.class);
        Map<String, Object> pay = new LinkedHashMap<>();
        pay.put("all_tenants_ms", ms(allNanos));
        pay.put("payslips", slips);
        pay.put("largest_tenant_ms", ms(Arrays.stream(perTenant).max().orElse(0)));
        pay.put("per_tenant", stats(perTenant));
        results.put("payroll_run_2026_06", pay);

        // payslip lookups now that there are payslips
        List<Target> paid = jdbc.query("select tenant_id, employee_id from payslips",
                (rs, i) -> new Target(rs.getLong(1), rs.getLong(2)));
        results.put("payslip_lookup", time(paid, t -> payroll.payslipFor(t.employeeId(), YearMonth.of(2026, 6))));

        ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        File out = new File("target/bench-" + label + ".json");
        out.getParentFile().mkdirs();
        mapper.writeValue(out, results);
        log.info("bench results:\n{}", mapper.writeValueAsString(results));
    }

    private Map<String, Object> time(List<Target> pool, Consumer<Target> op) {
        // warm up hibernate, the pool and mysql's buffer pool first
        for (int i = 0; i < 200; i++) {
            Target t = pool.get(rnd.nextInt(pool.size()));
            TenantContext.runAs(t.tenantId(), () -> op.accept(t));
        }
        long[] nanos = new long[iterations];
        for (int i = 0; i < iterations; i++) {
            Target t = pool.get(rnd.nextInt(pool.size()));
            long t0 = System.nanoTime();
            TenantContext.runAs(t.tenantId(), () -> op.accept(t));
            nanos[i] = System.nanoTime() - t0;
        }
        return stats(nanos);
    }

    private LocalDate randomDay() {
        return LocalDate.of(2016, 1, 1).plusDays(rnd.nextInt(4000));
    }

    static Map<String, Object> stats(long[] nanos) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("n", sorted.length);
        m.put("p50_ms", ms(pct(sorted, 50)));
        m.put("p95_ms", ms(pct(sorted, 95)));
        m.put("p99_ms", ms(pct(sorted, 99)));
        m.put("max_ms", ms(sorted[sorted.length - 1]));
        return m;
    }

    static long pct(long[] sorted, int p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(idx, sorted.length - 1))];
    }

    static double ms(long nanos) {
        return Math.round(nanos / 10_000.0) / 100.0;
    }
}
