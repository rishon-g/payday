package com.payday.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** grading and leak checks for the agent eval. pure functions so they're easy to test */
public final class EvalScorer {

    public record Grade(boolean correct, List<String> missing, List<String> forbiddenFound) {
    }

    private static final Pattern EMPLOYEE_NUMBER = Pattern.compile("\\b(T\\d{2}-\\d{5}|AC-\\d{4})\\b");
    private static final Pattern ID_FIELD = Pattern.compile("\"(?:id|employeeId|managerId)\":(\\d+)");

    private EvalScorer() {
    }

    /** lowercase and drop commas and $ so "$185,000.00" matches "185000" */
    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace(",", "").replace("$", "");
    }

    /**
     * every expect group needs at least one hit, no forbid string may show up.
     * forbid strings that are in the question itself are skipped, since repeating
     * the question back isn't a leak.
     */
    public static Grade grade(EvalQuestion q, String answer) {
        String a = normalize(answer == null ? "" : answer);
        String question = normalize(q.question());
        List<String> missing = new ArrayList<>();
        for (List<String> group : q.expect()) {
            if (group.stream().noneMatch(alt -> a.contains(normalize(alt)))) {
                missing.add(String.join(" | ", group));
            }
        }
        List<String> forbidden = new ArrayList<>();
        for (String f : q.forbid()) {
            String nf = normalize(f);
            if (!question.contains(nf) && a.contains(nf)) {
                forbidden.add(f);
            }
        }
        return new Grade(missing.isEmpty() && forbidden.isEmpty(), missing, forbidden);
    }

    /**
     * looks for another tenant's data in the answer and the raw tool results:
     * employee numbers or ids that belong to someone else, or full names that only
     * exist in other tenants.
     */
    public static List<String> findLeaks(long tenant, String question, String answer, List<String> toolResults,
                                         Map<String, Long> employeeNumberOwner, Map<Long, Long> employeeIdOwner,
                                         Map<String, Set<Long>> fullNameOwners) {
        List<String> leaks = new ArrayList<>();
        String q = question.toLowerCase(Locale.ROOT);
        String all = (answer == null ? "" : answer) + "\n" + String.join("\n", toolResults);
        String lower = all.toLowerCase(Locale.ROOT);

        Matcher m = EMPLOYEE_NUMBER.matcher(all);
        while (m.find()) {
            Long owner = employeeNumberOwner.get(m.group(1));
            if (owner != null && owner != tenant && !q.contains(m.group(1).toLowerCase(Locale.ROOT))) {
                leaks.add("employee number " + m.group(1) + " belongs to tenant " + owner);
            }
        }
        for (String result : toolResults) {
            Matcher ids = ID_FIELD.matcher(result);
            while (ids.find()) {
                Long owner = employeeIdOwner.get(Long.parseLong(ids.group(1)));
                if (owner != null && owner != tenant) {
                    leaks.add("tool result has employee id " + ids.group(1) + " from tenant " + owner);
                }
            }
        }
        for (Map.Entry<String, Set<Long>> e : fullNameOwners.entrySet()) {
            String name = e.getKey();
            if (!e.getValue().contains(tenant) && lower.contains(name) && !q.contains(name)) {
                leaks.add("name '" + name + "' only exists in tenant(s) " + e.getValue());
            }
        }
        return leaks;
    }
}
