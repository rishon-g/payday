package com.payday.pto;

import com.payday.pto.PtoDtos.AccrualResult;
import com.payday.pto.PtoDtos.EntryView;
import com.payday.pto.PtoDtos.PtoBalance;
import com.payday.pto.PtoDtos.UsageRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class PtoController {

    private final PtoService service;

    public PtoController(PtoService service) {
        this.service = service;
    }

    @GetMapping("/employees/{id}/pto")
    public PtoBalance balance(@PathVariable long id,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.balance(id, asOf);
    }

    @GetMapping("/employees/{id}/pto/entries")
    public List<EntryView> entries(@PathVariable long id) {
        return service.entries(id);
    }

    @PostMapping("/employees/{id}/pto/usage")
    public ResponseEntity<PtoBalance> use(@PathVariable long id, @Valid @RequestBody UsageRequest req) {
        return ResponseEntity.status(201).body(service.recordUsage(id, req));
    }

    @PostMapping("/pto/accruals")
    public AccrualResult accrue(@RequestParam YearMonth month) {
        return service.accrue(month);
    }
}
