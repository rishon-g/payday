package com.payday.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TenantContextTest {

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    void requireThrowsWhenEmpty() {
        assertThatThrownBy(TenantContext::require).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void callAsPutsBackThePreviousTenant() {
        TenantContext.set(1L);
        long inner = TenantContext.callAs(2L, TenantContext::require);
        assertThat(inner).isEqualTo(2L);
        assertThat(TenantContext.require()).isEqualTo(1L);
    }

    @Test
    void callAsClearsWhenThereWasNoTenantEvenOnError() {
        assertThatThrownBy(() -> TenantContext.runAs(3L, () -> {
            throw new RuntimeException("boom");
        })).hasMessage("boom");
        assertThat(TenantContext.current()).isEmpty();
    }
}
