package com.payday.tenant;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * swaps in a transaction manager that turns the tenant filter on for every
 * EntityManager it opens. open-in-view is off, so every jpa query runs inside
 * one of these transactions and gets "and tenant_id = ?" added.
 */
@Configuration
public class TenantTransactionConfig {

    @Bean
    public PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
        return new TenantAwareTransactionManager(emf);
    }

    static class TenantAwareTransactionManager extends JpaTransactionManager {

        TenantAwareTransactionManager(EntityManagerFactory emf) {
            super(emf);
        }

        @Override
        protected EntityManager createEntityManagerForTransaction() {
            EntityManager em = super.createEntityManagerForTransaction();
            // no tenant means platform code (seeder, startup), which runs unfiltered on purpose
            TenantContext.current().ifPresent(tenantId -> em.unwrap(Session.class)
                    .enableFilter(TenantScoped.FILTER)
                    .setParameter(TenantScoped.PARAM, tenantId));
            return em;
        }
    }
}
