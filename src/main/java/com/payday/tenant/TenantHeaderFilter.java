package com.payday.tenant;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * reads X-Tenant-Id on every /api request and puts it in TenantContext. bad or
 * unknown tenants get a 400 before any controller code runs.
 */
@Component
public class TenantHeaderFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Tenant-Id";

    private final TenantRepository tenants;
    private final ObjectMapper mapper;
    // tenants are never deleted so once we've seen one we can skip the lookup
    private final Set<Long> known = ConcurrentHashMap.newKeySet();

    public TenantHeaderFilter(TenantRepository tenants, ObjectMapper mapper) {
        this.tenants = tenants;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String raw = request.getHeader(HEADER);
        Long tenantId = parse(raw);
        if (tenantId == null) {
            reject(response, request, "missing or invalid " + HEADER + " header");
            return;
        }
        if (!known.contains(tenantId)) {
            if (!tenants.existsById(tenantId)) {
                reject(response, request, "unknown tenant " + tenantId);
                return;
            }
            known.add(tenantId);
        }
        TenantContext.set(tenantId);
        try {
            chain.doFilter(request, response);
        } finally {
            // threads are pooled, a leftover tenant would leak into the next request
            TenantContext.clear();
        }
    }

    private static Long parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.trim());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void reject(HttpServletResponse response, HttpServletRequest request, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setTitle("Bad tenant");
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), problem);
    }
}
