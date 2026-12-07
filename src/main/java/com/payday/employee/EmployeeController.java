package com.payday.employee;

import com.payday.employee.EmployeeDtos.ChangeRequest;
import com.payday.employee.EmployeeDtos.CreateEmployeeRequest;
import com.payday.employee.EmployeeDtos.EmployeeSummary;
import com.payday.employee.EmployeeDtos.EmployeeView;
import com.payday.employee.EmployeeDtos.VersionView;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/employees")
public class EmployeeController {

    private final EmployeeService service;

    public EmployeeController(EmployeeService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<EmployeeView> create(@Valid @RequestBody CreateEmployeeRequest req) {
        EmployeeView created = service.create(req);
        return ResponseEntity.created(URI.create("/api/employees/" + created.id())).body(created);
    }

    @GetMapping
    public List<EmployeeSummary> search(@RequestParam(defaultValue = "") String q,
                                        @RequestParam(defaultValue = "50") int limit) {
        return service.search(q, Math.max(1, Math.min(limit, 200)));
    }

    @GetMapping("/{id}")
    public EmployeeView get(@PathVariable long id,
                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.getAsOf(id, asOf);
    }

    @GetMapping("/{id}/history")
    public List<VersionView> history(@PathVariable long id) {
        return service.history(id);
    }

    @PostMapping("/{id}/changes")
    public ResponseEntity<EmployeeView> change(@PathVariable long id, @Valid @RequestBody ChangeRequest req) {
        return ResponseEntity.status(201).body(service.applyChange(id, req));
    }

    @GetMapping("/{id}/reports")
    public List<EmployeeSummary> reports(@PathVariable long id) {
        return service.directReports(id);
    }
}
