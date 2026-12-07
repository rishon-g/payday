package com.payday.payroll;

import com.payday.payroll.PayrollDtos.PayslipView;
import com.payday.payroll.PayrollDtos.RunOutcome;
import com.payday.payroll.PayrollDtos.RunRequest;
import com.payday.payroll.PayrollDtos.RunView;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.YearMonth;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class PayrollController {

    private final PayrollService service;

    public PayrollController(PayrollService service) {
        this.service = service;
    }

    /** 201 for a new run, 200 when an earlier run for the same period comes back */
    @PostMapping("/payroll-runs")
    public ResponseEntity<RunView> run(@Valid @RequestBody RunRequest req,
                                       @RequestHeader(name = "Idempotency-Key", required = false) String key) {
        if (key != null && (key.isBlank() || key.length() > 80)) {
            throw new IllegalArgumentException("Idempotency-Key must be 1 to 80 characters");
        }
        RunOutcome outcome = service.run(req.period(), key);
        if (outcome.created()) {
            return ResponseEntity.created(URI.create("/api/payroll-runs/" + outcome.run().id())).body(outcome.run());
        }
        return ResponseEntity.ok(outcome.run());
    }

    @GetMapping("/payroll-runs")
    public List<RunView> list(@RequestParam(defaultValue = "24") int limit) {
        return service.list(Math.max(1, Math.min(limit, 100)));
    }

    @GetMapping("/payroll-runs/{id}")
    public RunView get(@PathVariable long id) {
        return service.get(id);
    }

    @GetMapping("/payroll-runs/{id}/payslips")
    public List<PayslipView> payslips(@PathVariable long id, @RequestParam(defaultValue = "100") int limit) {
        return service.payslips(id, Math.max(1, Math.min(limit, 1000)));
    }

    @GetMapping("/employees/{id}/payslips/{period}")
    public PayslipView payslip(@PathVariable long id, @PathVariable YearMonth period) {
        return service.payslipFor(id, period);
    }
}
