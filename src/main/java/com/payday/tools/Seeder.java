package com.payday.tools;

import com.payday.pto.PtoService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import net.datafaker.Faker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * fills the db with fake tenants, employees, versions and a year of pto.
 * the random seed is fixed so every run makes the same data, which the agent
 * eval depends on. run with --payday.seed.enabled=true
 *
 * writes straight through jdbc batches since it works across all tenants on purpose.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "payday.seed.enabled", havingValue = "true")
public class Seeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(Seeder.class);
    private static final int BATCH = 2000;
    private static final LocalDate OPEN = LocalDate.of(9999, 12, 31);
    private static final LocalDate LAST_CHANGE = LocalDate.of(2027, 2, 28);
    private static final YearMonth PTO_FROM = YearMonth.of(2026, 1);
    private static final YearMonth PTO_TO = YearMonth.of(2026, 12);

    private static final String[][] LADDERS = {
            {"Engineering", "Software Engineer I", "Software Engineer II", "Senior Software Engineer", "Staff Engineer", "Engineering Manager"},
            {"Finance", "Financial Analyst", "Senior Financial Analyst", "Finance Manager", "Controller", "VP Finance"},
            {"People", "HR Coordinator", "HR Generalist", "HR Business Partner", "HR Manager", "VP People"},
            {"Sales", "Sales Development Rep", "Account Executive", "Senior Account Executive", "Sales Manager", "VP Sales"},
            {"Support", "Support Specialist", "Senior Support Specialist", "Support Lead", "Support Manager", "Director of Support"},
            {"Operations", "Operations Associate", "Operations Analyst", "Senior Operations Analyst", "Operations Manager", "COO"},
    };
    private static final int[] LEVEL_BASE = {58000, 76000, 98000, 128000, 160000};

    private final JdbcTemplate jdbc;
    private final int tenantCount;
    private final int employeeCount;
    private final boolean reset;

    private final Random rnd = new Random(42);
    private final Faker faker = new Faker(Locale.CANADA, new Random(7));

    private long nextEmployeeId = 1;

    public Seeder(JdbcTemplate jdbc,
                  @Value("${payday.seed.tenants:25}") int tenantCount,
                  @Value("${payday.seed.employees:10000}") int employeeCount,
                  @Value("${payday.seed.reset:false}") boolean reset) {
        this.jdbc = jdbc;
        this.tenantCount = tenantCount;
        this.employeeCount = employeeCount;
        this.reset = reset;
    }

    @Override
    public void run(String... args) {
        Integer existing = jdbc.queryForObject("select count(*) from tenants", Integer.class);
        if (existing != null && existing > 0) {
            if (!reset) {
                log.info("seed skipped, {} tenants already exist (pass --payday.seed.reset=true to wipe)", existing);
                return;
            }
            wipe();
        }
        long t0 = System.nanoTime();
        int[] sizes = tenantSizes();
        List<Object[]> employees = new ArrayList<>();
        List<Object[]> versions = new ArrayList<>();
        List<Object[]> pto = new ArrayList<>();
        for (int t = 0; t < tenantCount; t++) {
            long tenantId = t + 1;
            jdbc.update("insert into tenants (id, name) values (?, ?)", tenantId, tenantName(t));
            if (t == 0) {
                plantKnownPeople(tenantId, employees, versions, pto);
            }
            int remaining = sizes[t] - (t == 0 ? PLANTED : 0);
            seedTenant(tenantId, remaining, t == 0 ? firstPlantedId : null, employees, versions, pto);
        }
        insertAll(employees, versions, pto);
        log.info("seeded {} tenants, {} employees, {} versions, {} pto entries in {} ms",
                tenantCount, employees.size(), versions.size(), pto.size(), (System.nanoTime() - t0) / 1_000_000);
    }

    // ---- tenants ----

    /** uneven sizes like real customers: tenant i gets a share proportional to i+1 */
    int[] tenantSizes() {
        int weightSum = tenantCount * (tenantCount + 1) / 2;
        int[] sizes = new int[tenantCount];
        int total = 0;
        for (int i = 0; i < tenantCount; i++) {
            sizes[i] = Math.max(PLANTED + 5, (int) Math.round((double) employeeCount * (i + 1) / weightSum));
            total += sizes[i];
        }
        // fix rounding so the total is exact
        sizes[tenantCount - 1] += employeeCount - total;
        return sizes;
    }

    private final Set<String> usedNames = new HashSet<>();

    private String tenantName(int index) {
        if (index == 0) {
            return "Acme Robotics";
        }
        String name;
        do {
            name = faker.company().name();
        } while (!usedNames.add(name) || name.length() > 120);
        return name;
    }

    // ---- planted people the agent eval asks about ----

    static final int PLANTED = 6;
    private Long firstPlantedId;

    private void plantKnownPeople(long tenantId, List<Object[]> employees, List<Object[]> versions, List<Object[]> pto) {
        long maya = nextEmployeeId++;
        firstPlantedId = maya;
        employees.add(emp(maya, tenantId, "AC-0001", "Maya", "Patel", null, LocalDate.of(2019, 3, 4)));
        versions.add(ver(tenantId, maya, "VP Engineering", "Engineering", "185000", LocalDate.of(2019, 3, 4), LocalDate.of(2026, 4, 1)));
        versions.add(ver(tenantId, maya, "CTO", "Engineering", "215000", LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 16)));
        versions.add(ver(tenantId, maya, "CTO", "Engineering", "232000", LocalDate.of(2027, 3, 16), OPEN));

        long jordan = nextEmployeeId++;
        employees.add(emp(jordan, tenantId, "AC-0002", "Jordan", "Reyes", maya, LocalDate.of(2021, 6, 14)));
        versions.add(ver(tenantId, jordan, "Senior Software Engineer", "Engineering", "132000", LocalDate.of(2021, 6, 14), LocalDate.of(2026, 9, 1)));
        versions.add(ver(tenantId, jordan, "Engineering Manager", "Engineering", "158000", LocalDate.of(2026, 9, 1), OPEN));

        long alexA = nextEmployeeId++;
        employees.add(emp(alexA, tenantId, "AC-0003", "Alex", "Kim", jordan, LocalDate.of(2023, 1, 9)));
        versions.add(ver(tenantId, alexA, "Software Engineer II", "Engineering", "104000", LocalDate.of(2023, 1, 9), OPEN));

        long alexB = nextEmployeeId++;
        employees.add(emp(alexB, tenantId, "AC-0004", "Alex", "Kim", maya, LocalDate.of(2024, 8, 19)));
        versions.add(ver(tenantId, alexB, "Financial Analyst", "Finance", "71000", LocalDate.of(2024, 8, 19), OPEN));

        long priya = nextEmployeeId++;
        employees.add(emp(priya, tenantId, "AC-0005", "Priya", "Nair", jordan, LocalDate.of(2026, 5, 18)));
        versions.add(ver(tenantId, priya, "Software Engineer I", "Engineering", "82000", LocalDate.of(2026, 5, 18), OPEN));

        long omar = nextEmployeeId++;
        employees.add(emp(omar, tenantId, "AC-0006", "Omar", "Haddad", jordan, LocalDate.of(2027, 1, 11)));
        versions.add(ver(tenantId, omar, "Software Engineer II", "Engineering", "109000", LocalDate.of(2027, 1, 11), OPEN));

        for (long id = maya; id <= omar; id++) {
            LocalDate hire = (LocalDate) employees.get((int) (id - maya))[7];
            addPto(tenantId, id, hire, pto, id == maya ? 3 : 1);
        }
    }

    // ---- generated people ----

    private void seedTenant(long tenantId, int n, Long existingRoot, List<Object[]> employees,
                            List<Object[]> versions, List<Object[]> pto) {
        String prefix = String.format("T%02d-", tenantId);
        long first = nextEmployeeId;
        long root = existingRoot != null ? existingRoot : first;
        int managerPool = Math.max(1, n / 10);
        for (int i = 0; i < n; i++) {
            long id = nextEmployeeId++;
            Long manager;
            if (existingRoot == null && i == 0) {
                manager = null;
            } else if (i == 0) {
                manager = root;
            } else {
                manager = first + rnd.nextInt(Math.min(i, managerPool));
            }
            LocalDate hire = i == 0 && existingRoot == null
                    ? LocalDate.of(2015, 1, 5)
                    : LocalDate.of(2015, 1, 1).plusDays(rnd.nextInt(4350));
            String firstName = faker.name().firstName();
            String lastName = faker.name().lastName();
            employees.add(emp(id, tenantId, prefix + String.format("%05d", i + 1), firstName, lastName, manager, hire));
            addVersions(tenantId, id, hire, versions);
            addPto(tenantId, id, hire, pto, rnd.nextInt(5));
        }
    }

    private void addVersions(long tenantId, long employeeId, LocalDate hire, List<Object[]> versions) {
        String[] ladder = LADDERS[rnd.nextInt(LADDERS.length)];
        int level = rnd.nextInt(3);
        BigDecimal salary = BigDecimal.valueOf(LEVEL_BASE[level] + rnd.nextInt(12) * 1000L);
        int changes = rnd.nextInt(4);
        LocalDate from = hire;
        for (int c = 0; c <= changes; c++) {
            LocalDate next = c == changes ? OPEN : from.plusDays(120 + rnd.nextInt(400));
            if (!next.equals(OPEN) && next.isAfter(LAST_CHANGE)) {
                next = OPEN;
            }
            versions.add(ver(tenantId, employeeId, ladder[level + 1], ladder[0], salary.toPlainString(), from, next));
            if (next.equals(OPEN)) {
                break;
            }
            boolean promotion = level < 4 && rnd.nextInt(3) == 0;
            if (promotion) {
                level++;
            }
            double bump = promotion ? 0.08 + rnd.nextDouble() * 0.07 : 0.03 + rnd.nextDouble() * 0.03;
            salary = salary.multiply(BigDecimal.valueOf(1 + bump)).setScale(-2, RoundingMode.HALF_UP).setScale(2);
            from = next;
        }
    }

    /** carryover, monthly accruals, and a few days off that never overdraw */
    private void addPto(long tenantId, long employeeId, LocalDate hire, List<Object[]> pto, int usageCount) {
        BigDecimal balance = BigDecimal.ZERO;
        if (hire.isBefore(PTO_FROM.atDay(1))) {
            BigDecimal carry = BigDecimal.valueOf(rnd.nextInt(11)).divide(BigDecimal.TWO);
            if (carry.signum() > 0) {
                pto.add(new Object[]{tenantId, employeeId, Date.valueOf(PTO_FROM.atDay(1)), "ADJUSTMENT", carry,
                        "carryover from 2025", null});
                balance = balance.add(carry);
            }
        }
        List<LocalDate> usageDays = new ArrayList<>();
        for (int u = 0; u < usageCount; u++) {
            usageDays.add(PTO_FROM.atDay(1).plusDays(rnd.nextInt(365)));
        }
        usageDays.sort(null);
        int nextUsage = 0;
        for (YearMonth m = PTO_FROM; !m.isAfter(PTO_TO); m = m.plusMonths(1)) {
            // usage inside this month goes before the month end accrual
            while (nextUsage < usageDays.size() && YearMonth.from(usageDays.get(nextUsage)).equals(m)) {
                LocalDate day = usageDays.get(nextUsage++);
                BigDecimal days = BigDecimal.valueOf(1 + rnd.nextInt(3));
                if (!day.isBefore(hire) && days.compareTo(balance) <= 0) {
                    pto.add(new Object[]{tenantId, employeeId, Date.valueOf(day), "USAGE", days.negate(), "vacation", null});
                    balance = balance.subtract(days);
                }
            }
            LocalDate end = m.atEndOfMonth();
            if (!hire.isAfter(end)) {
                pto.add(new Object[]{tenantId, employeeId, Date.valueOf(end), "ACCRUAL", PtoService.MONTHLY_ACCRUAL,
                        "monthly accrual " + m, PtoService.sourceKey(m)});
                balance = balance.add(PtoService.MONTHLY_ACCRUAL);
            }
        }
    }

    // ---- rows ----

    private static Object[] emp(long id, long tenantId, String number, String first, String last, Long manager,
                                LocalDate hire) {
        String email = (first + "." + last + "." + id + "@example.com").toLowerCase().replaceAll("[^a-z0-9.@]", "");
        return new Object[]{id, tenantId, number, first, last, email, manager, hire};
    }

    private static Object[] ver(long tenantId, long employeeId, String title, String dept, String salary,
                                LocalDate from, LocalDate to) {
        return new Object[]{tenantId, employeeId, title, dept, new BigDecimal(salary), Date.valueOf(from), Date.valueOf(to)};
    }

    private void insertAll(List<Object[]> employees, List<Object[]> versions, List<Object[]> pto) {
        List<Object[]> empRows = employees.stream()
                .map(e -> new Object[]{e[0], e[1], e[2], e[3], e[4], e[5], e[6], Date.valueOf((LocalDate) e[7])})
                .toList();
        // managers always have lower ids so inserting in id order keeps the fk happy
        batch("insert into employees (id, tenant_id, employee_number, first_name, last_name, email, manager_id, hire_date) "
                + "values (?, ?, ?, ?, ?, ?, ?, ?)", empRows);
        batch("insert into employee_versions (tenant_id, employee_id, title, department, annual_salary, valid_from, valid_to) "
                + "values (?, ?, ?, ?, ?, ?, ?)", versions);
        batch("insert into pto_ledger (tenant_id, employee_id, entry_date, entry_type, days, note, source_key) "
                + "values (?, ?, ?, ?, ?, ?, ?)", pto);
    }

    private void batch(String sql, List<Object[]> rows) {
        for (int i = 0; i < rows.size(); i += BATCH) {
            jdbc.batchUpdate(sql, rows.subList(i, Math.min(rows.size(), i + BATCH)));
        }
    }

    private void wipe() {
        log.info("wiping existing data");
        for (String table : List.of("payslips", "payroll_runs", "pto_ledger", "employee_versions")) {
            jdbc.update("delete from " + table);
        }
        jdbc.update("update employees set manager_id = null");
        jdbc.update("delete from employees");
        jdbc.update("delete from tenants");
    }
}
