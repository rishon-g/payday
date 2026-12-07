package com.payday.tenant;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * holds the tenant id for the current thread. the http filter sets it from the
 * X-Tenant-Id header and clears it when the request is done.
 */
public final class TenantContext {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(long tenantId) {
        CURRENT.set(tenantId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static Optional<Long> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** throws if nobody set a tenant, better to fail loud than run unscoped */
    public static long require() {
        Long id = CURRENT.get();
        if (id == null) {
            throw new IllegalStateException("no tenant in context");
        }
        return id;
    }

    /** runs work as a given tenant then puts back whatever was there before */
    public static <T> T callAs(long tenantId, Supplier<T> work) {
        Long previous = CURRENT.get();
        CURRENT.set(tenantId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public static void runAs(long tenantId, Runnable work) {
        callAs(tenantId, () -> {
            work.run();
            return null;
        });
    }
}
