package com.payday.employee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payday.common.BusinessRuleException;
import com.payday.employee.VersionTimeline.Span;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class VersionTimelineTest {

    private static final LocalDate JAN = LocalDate.of(2027, 1, 1);
    private static final LocalDate MAR = LocalDate.of(2027, 3, 1);
    private static final LocalDate JUN = LocalDate.of(2027, 6, 1);

    private final List<Span> twoVersions = List.of(
            new Span(JAN, MAR),
            new Span(MAR, EmployeeVersion.OPEN_END));

    @Test
    void picksTheOpenVersionForAFutureChange() {
        assertThat(VersionTimeline.versionToClose(twoVersions, JUN)).isEqualTo(1);
    }

    @Test
    void rejectsAChangeOnAnExistingStartDate() {
        assertThatThrownBy(() -> VersionTimeline.versionToClose(twoVersions, MAR))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("VERSION_EXISTS");
    }

    @Test
    void rejectsAChangeBeforeTheFirstVersion() {
        assertThatThrownBy(() -> VersionTimeline.versionToClose(twoVersions, JAN.minusDays(1)))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("BEFORE_HIRE");
    }

    @Test
    void rejectsABackdatedChangeInFrontOfALaterVersion() {
        // feb 1 sits inside the first version but march already exists after it
        assertThatThrownBy(() -> VersionTimeline.versionToClose(twoVersions, LocalDate.of(2027, 2, 1)))
                .isInstanceOf(BusinessRuleException.class)
                .extracting("code").isEqualTo("FUTURE_VERSION_EXISTS");
    }

    @Test
    void detectsOverlapInAnyOrder() {
        List<Span> bad = List.of(new Span(MAR, EmployeeVersion.OPEN_END), new Span(JAN, JUN));
        assertThatThrownBy(() -> VersionTimeline.assertNoOverlap(bad))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void touchingRangesDoNotOverlap() {
        VersionTimeline.assertNoOverlap(twoVersions);
        assertThat(new Span(JAN, MAR).overlaps(new Span(MAR, JUN))).isFalse();
    }
}
