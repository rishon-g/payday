package com.payday.support;

import java.util.Map;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** thin wrapper so tests don't repeat the tenant header everywhere */
public final class Api {

    private final TestRestTemplate rest;
    private final Long tenantId;

    public Api(TestRestTemplate rest, Long tenantId) {
        this.rest = rest;
        this.tenantId = tenantId;
    }

    public ResponseEntity<Map> get(String path) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(null)), Map.class);
    }

    public ResponseEntity<Map> post(String path, Object body) {
        return post(path, body, null);
    }

    public ResponseEntity<Map> post(String path, Object body, String idempotencyKey) {
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers(idempotencyKey)), Map.class);
    }

    public ResponseEntity<Object[]> getList(String path) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(null)), Object[].class);
    }

    private HttpHeaders headers(String idempotencyKey) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (tenantId != null) {
            h.set("X-Tenant-Id", tenantId.toString());
        }
        if (idempotencyKey != null) {
            h.set("Idempotency-Key", idempotencyKey);
        }
        return h;
    }
}
