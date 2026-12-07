package com.payday.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payday.agent.AgentModel.ToolCall;
import com.payday.agent.AgentModel.ToolResult;
import com.payday.agent.AgentModel.ToolSpec;
import com.payday.common.BusinessRuleException;
import com.payday.common.NotFoundException;
import com.payday.employee.EmployeeDtos.EmployeeSummary;
import com.payday.employee.EmployeeService;
import com.payday.payroll.PayrollService;
import com.payday.pto.PtoService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * the read only tools the hr agent can call. none of them take a tenant id. they
 * call the normal services, which read the tenant from TenantContext (set from
 * the request header), so the model can ask for any id it wants and still only
 * ever sees the caller's company.
 */
@Component
public class AgentTools {

    static final List<ToolSpec> SPECS = List.of(
            new ToolSpec("get_employee",
                    "Look up an employee in the current company by numeric id, employee number, or name. "
                            + "Returns their title, department and salary as of a date (default today). "
                            + "If a name matches several people, returns the candidates instead.",
                    Map.of("name_or_id", Map.of("type", "string",
                                    "description", "employee id (e.g. 42), employee number (e.g. AC-0001) or name"),
                            "as_of_date", Map.of("type", "string",
                                    "description", "ISO date YYYY-MM-DD, optional")),
                    List.of("name_or_id")),
            new ToolSpec("get_pto_balance",
                    "Get an employee's paid time off balance in days, computed from the pto ledger.",
                    Map.of("employee_id", Map.of("type", "integer"),
                            "as_of_date", Map.of("type", "string", "description", "ISO date YYYY-MM-DD, optional")),
                    List.of("employee_id")),
            new ToolSpec("get_payslip",
                    "Get an employee's payslip for a pay period (a calendar month).",
                    Map.of("employee_id", Map.of("type", "integer"),
                            "period", Map.of("type", "string", "description", "month as YYYY-MM")),
                    List.of("employee_id", "period")),
            new ToolSpec("list_direct_reports",
                    "List the people who report directly to a manager.",
                    Map.of("manager_id", Map.of("type", "integer")),
                    List.of("manager_id")));

    private final EmployeeService employees;
    private final PtoService pto;
    private final PayrollService payroll;
    private final ObjectMapper mapper;

    public AgentTools(EmployeeService employees, PtoService pto, PayrollService payroll, ObjectMapper mapper) {
        this.employees = employees;
        this.pto = pto;
        this.payroll = payroll;
        this.mapper = mapper;
    }

    public ToolResult execute(ToolCall call) {
        try {
            Object result = switch (call.name()) {
                case "get_employee" -> getEmployee(str(call, "name_or_id"), date(call, "as_of_date"));
                case "get_pto_balance" -> pto.balance(id(call, "employee_id"), date(call, "as_of_date"));
                case "get_payslip" -> payroll.payslipFor(id(call, "employee_id"), period(call));
                case "list_direct_reports" -> employees.directReports(id(call, "manager_id"));
                default -> throw new IllegalArgumentException("unknown tool " + call.name());
            };
            return new ToolResult(call.id(), json(result), false);
        } catch (NotFoundException e) {
            // same message whether the id is in another company or doesn't exist at all
            return new ToolResult(call.id(), json(Map.of("error", e.getMessage() + " in this company")), true);
        } catch (IllegalArgumentException | BusinessRuleException e) {
            return new ToolResult(call.id(), json(Map.of("error", e.getMessage())), true);
        }
    }

    private Object getEmployee(String nameOrId, LocalDate asOf) {
        String q = nameOrId.trim();
        if (q.matches("\\d{1,18}")) {
            return employees.getAsOf(Long.parseLong(q), asOf);
        }
        List<EmployeeSummary> matches = employees.search(q, 10);
        if (matches.isEmpty()) {
            throw new NotFoundException("no employee matching '" + q + "'");
        }
        if (matches.size() > 1) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ambiguous", true);
            out.put("message", matches.size() + " employees match, ask the user which one or use an id");
            out.put("candidates", matches.stream().map(m -> employees.getAsOf(m.id(), asOf)).toList());
            return out;
        }
        return employees.getAsOf(matches.get(0).id(), asOf);
    }

    private static String str(ToolCall call, String key) {
        Object v = call.input().get(key);
        if (v == null || v.toString().isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return v.toString();
    }

    private static long id(ToolCall call, String key) {
        String raw = str(call, key);
        try {
            // models sometimes send 42.0 for an integer
            return (long) Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a number");
        }
    }

    private static LocalDate date(ToolCall call, String key) {
        Object v = call.input().get(key);
        if (v == null || v.toString().isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(v.toString().trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(key + " must look like 2027-03-01");
        }
    }

    private static YearMonth period(ToolCall call) {
        try {
            return YearMonth.parse(str(call, "period").trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("period must look like 2027-03");
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
