package com.payday.employee;

import com.payday.common.BusinessRuleException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * pure rules for effective dated changes. kept apart from jpa so it's easy to
 * unit test.
 */
public final class VersionTimeline {

    /** just the dates of a version, enough to reason about the timeline */
    public record Span(LocalDate from, LocalDate to) {
        public boolean overlaps(Span other) {
            return from.isBefore(other.to) && other.from.isBefore(to);
        }
    }

    private VersionTimeline() {
    }

    /**
     * picks the version a change dated effectiveDate should close. rejects dates
     * before the first version, dates that already start a version, and changes
     * placed in front of a future dated version.
     */
    public static int versionToClose(List<Span> spans, LocalDate effectiveDate) {
        if (spans.isEmpty()) {
            throw new IllegalStateException("employee has no versions");
        }
        int found = -1;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s.from().equals(effectiveDate)) {
                throw new BusinessRuleException("VERSION_EXISTS",
                        "a version already starts on " + effectiveDate);
            }
            if (s.from().isAfter(effectiveDate)) {
                if (i == 0) {
                    throw new BusinessRuleException("BEFORE_HIRE",
                            "change date " + effectiveDate + " is before the first version");
                }
                throw new BusinessRuleException("FUTURE_VERSION_EXISTS",
                        "a later version starts on " + s.from() + ", changes can't be placed in front of it");
            }
            if (!s.from().isAfter(effectiveDate) && s.to().isAfter(effectiveDate)) {
                found = i;
            }
        }
        if (found == -1) {
            throw new BusinessRuleException("NO_ACTIVE_VERSION",
                    "no version is active on " + effectiveDate);
        }
        return found;
    }

    /** throws if any two spans overlap. sorts a copy so callers can pass any order */
    public static void assertNoOverlap(List<Span> spans) {
        List<Span> sorted = spans.stream().sorted(Comparator.comparing(Span::from)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            Span prev = sorted.get(i - 1);
            Span cur = sorted.get(i);
            if (prev.overlaps(cur)) {
                throw new IllegalStateException("versions overlap: " + prev + " and " + cur);
            }
        }
    }
}
