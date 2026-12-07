package com.payday.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import org.hibernate.annotations.FilterDef;
import org.hibernate.annotations.ParamDef;

/**
 * base class for every table that belongs to a tenant. tenant_id is filled in
 * from TenantContext on insert so callers can't pick it themselves.
 */
@MappedSuperclass
@FilterDef(name = TenantScoped.FILTER,
        parameters = @ParamDef(name = TenantScoped.PARAM, type = Long.class),
        defaultCondition = "tenant_id = :" + TenantScoped.PARAM)
public abstract class TenantScoped {

    public static final String FILTER = "tenantFilter";
    public static final String PARAM = "tenantId";

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @PrePersist
    void assignTenant() {
        long current = TenantContext.require();
        if (tenantId != null && tenantId != current) {
            throw new IllegalStateException("entity tenant does not match the current tenant");
        }
        tenantId = current;
    }

    public Long getTenantId() {
        return tenantId;
    }
}
