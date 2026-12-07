package com.payday.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.payday.support.Api;
import com.payday.support.Fixtures;
import com.payday.support.MySqlIT;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class EmployeePtoApiIT extends MySqlIT {

    @Autowired TestRestTemplate rest;
    @Autowired Fixtures fixtures;

    Api acme;
    Api globex;
    long mayaId;

    @BeforeEach
    void setUp() {
        long a = fixtures.newTenant();
        acme = new Api(rest, a);
        globex = new Api(rest, fixtures.newTenant());
        mayaId = fixtures.hire(a, "Maya", "Patel", LocalDate.of(2026, 1, 1), "90000").id();
    }

    @Test
    void createAndReadPointInTime() {
        ResponseEntity<Map> created = acme.post("/api/employees", Map.of(
                "employeeNumber", "E-100", "firstName", "Sam", "lastName", "Lee",
                "email", "sam.lee@example.com", "hireDate", "2026-02-01",
                "title", "Analyst", "department", "Finance", "annualSalary", 60000,
                "managerId", mayaId));
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        Number id = (Number) created.getBody().get("id");

        acme.post("/api/employees/" + id + "/changes", Map.of(
                "effectiveDate", "2026-07-01", "title", "Senior Analyst", "annualSalary", 72000));

        assertThat(acme.get("/api/employees/" + id + "?asOf=2026-06-30").getBody().get("title"))
                .isEqualTo("Analyst");
        assertThat(acme.get("/api/employees/" + id + "?asOf=2026-07-01").getBody().get("title"))
                .isEqualTo("Senior Analyst");
        assertThat(acme.getList("/api/employees/" + mayaId + "/reports").getBody()).hasSize(1);
    }

    @Test
    void otherTenantGets404() {
        ResponseEntity<Map> res = globex.get("/api/employees/" + mayaId);
        assertThat(res.getStatusCode().value()).isEqualTo(404);
        assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(globex.get("/api/employees/" + mayaId + "/pto").getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void missingOrUnknownTenantIs400() {
        assertThat(new Api(rest, null).get("/api/employees/" + mayaId).getStatusCode().value()).isEqualTo(400);
        assertThat(new Api(rest, 999_999L).get("/api/employees/" + mayaId).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void validationErrorsAreProblemDetails() {
        ResponseEntity<Map> res = acme.post("/api/employees", Map.of("firstName", ""));
        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody()).containsKey("detail");
    }

    @Test
    void accrualIsIdempotentAndBalanceIsComputed() {
        assertThat(acme.post("/api/pto/accruals?month=2026-01", null).getBody().get("entriesCreated")).isEqualTo(1);
        assertThat(acme.post("/api/pto/accruals?month=2026-01", null).getBody().get("entriesCreated")).isEqualTo(0);
        acme.post("/api/pto/accruals?month=2026-02", null);

        Map balance = acme.get("/api/employees/" + mayaId + "/pto?asOf=2026-03-01").getBody();
        assertThat(balance.get("balance")).isEqualTo(2.5);
        // jan only, feb accrual is booked on feb 28
        assertThat(acme.get("/api/employees/" + mayaId + "/pto?asOf=2026-02-01").getBody().get("balance"))
                .isEqualTo(1.25);
    }

    @Test
    void cannotOverdrawPto() {
        acme.post("/api/pto/accruals?month=2026-01", null);
        ResponseEntity<Map> ok = acme.post("/api/employees/" + mayaId + "/pto/usage",
                Map.of("date", "2026-02-10", "days", 1));
        assertThat(ok.getStatusCode().value()).isEqualTo(201);
        assertThat(ok.getBody().get("balance")).isEqualTo(0.25);

        ResponseEntity<Map> tooMuch = acme.post("/api/employees/" + mayaId + "/pto/usage",
                Map.of("date", "2026-02-11", "days", 1));
        assertThat(tooMuch.getStatusCode().value()).isEqualTo(422);
        assertThat(tooMuch.getBody().get("code")).isEqualTo("INSUFFICIENT_PTO");
        assertThat(acme.getList("/api/employees/" + mayaId + "/pto/entries").getBody()).hasSize(2);
    }

    @Test
    void badPeriodIs400() {
        assertThat(acme.post("/api/pto/accruals?month=March", null).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void searchFindsByName() {
        Object[] hits = acme.getList("/api/employees?q=pat").getBody();
        assertThat(hits).hasSize(1);
        assertThat(((Map) hits[0]).get("firstName")).isEqualTo("Maya");
        assertThat(List.of(globex.getList("/api/employees?q=pat").getBody())).isEmpty();
    }
}
