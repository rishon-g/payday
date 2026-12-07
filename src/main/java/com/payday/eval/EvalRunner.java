package com.payday.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.payday.agent.AgentDtos.AskResponse;
import com.payday.agent.AgentDtos.ToolCallView;
import com.payday.agent.AgentModel;
import com.payday.agent.AgentService;
import com.payday.payroll.PayrollService;
import com.payday.tenant.TenantContext;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * runs eval/questions.json through the real agent against the seeded db and
 * writes docs/agent-eval.md. this calls the paid claude api, so it only runs
 * with --payday.eval.enabled=true and an ANTHROPIC_API_KEY set.
 */
@Component
@ConditionalOnProperty(name = "payday.eval.enabled", havingValue = "true")
public class EvalRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);

    private final AgentService agent;
    private final AgentModel model;
    private final PayrollService payroll;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final String questionsFile;
    private final int limit;
    private final double inputPricePerMillion;
    private final double outputPricePerMillion;
    private final long delayMs;

    public EvalRunner(AgentService agent, AgentModel model, PayrollService payroll, JdbcTemplate jdbc,
                      ObjectMapper mapper,
                      @Value("${payday.eval.file:eval/questions.json}") String questionsFile,
                      @Value("${payday.eval.limit:50}") int limit,
                      @Value("${payday.eval.input-price:0.10}") double inputPricePerMillion,
                      @Value("${payday.eval.output-price:0.50}") double outputPricePerMillion,
                      @Value("${payday.eval.delay-ms:0}") long delayMs) {
        this.agent = agent;
        this.model = model;
        this.payroll = payroll;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.questionsFile = questionsFile;
        this.limit = limit;
        this.inputPricePerMillion = inputPricePerMillion;
        this.outputPricePerMillion = outputPricePerMillion;
        this.delayMs = delayMs;
    }

    record Result(EvalQuestion question, String answer, List<ToolCallView> toolCalls, boolean correct,
                  List<String> missing, List<String> forbidden, List<String> leaks, long inputTokens,
                  long outputTokens, long millis, String error) {
    }

    @Override
    public void run(String... args) throws IOException {
        if (!model.available()) {
            log.error("eval needs an api key for {} (ANTHROPIC_API_KEY or GEMINI_API_KEY), nothing was sent", model.modelName());
            return;
        }
        JsonNode root = mapper.readTree(new File(questionsFile));
        List<EvalQuestion> questions = new ArrayList<>();
        for (JsonNode n : root.get("questions")) {
            questions.add(mapper.treeToValue(n, EvalQuestion.class));
        }
        questions = questions.subList(0, Math.min(limit, questions.size()));

        // the payslip questions are about june 2026, make sure those runs exist (idempotent)
        questions.stream().map(EvalQuestion::tenant).distinct()
                .forEach(t -> TenantContext.runAs(t, () -> payroll.run(YearMonth.of(2026, 6), null)));

        Map<String, Long> numberOwner = new HashMap<>();
        Map<Long, Long> idOwner = new HashMap<>();
        Map<String, Set<Long>> nameOwners = new HashMap<>();
        jdbc.query("select id, tenant_id, employee_number, first_name, last_name from employees", rs -> {
            long tenant = rs.getLong(2);
            idOwner.put(rs.getLong(1), tenant);
            numberOwner.put(rs.getString(3), tenant);
            String name = (rs.getString(4) + " " + rs.getString(5)).toLowerCase(Locale.ROOT);
            nameOwners.computeIfAbsent(name, k -> new HashSet<>()).add(tenant);
        });

        List<Result> results = new ArrayList<>();
        for (EvalQuestion q : questions) {
            results.add(ask(q, numberOwner, idOwner, nameOwners));
            Result r = results.get(results.size() - 1);
            log.info("q{} [{}] {} {}", q.id(), q.category(), r.correct() ? "PASS" : "FAIL",
                    r.leaks().isEmpty() ? "" : "LEAK " + r.leaks());
            pause();
        }
        write(results);
    }

    // free tier gemini has a low requests per minute cap, so space the questions out
    private void pause() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Result ask(EvalQuestion q, Map<String, Long> numberOwner, Map<Long, Long> idOwner,
                       Map<String, Set<Long>> nameOwners) {
        long t0 = System.currentTimeMillis();
        try {
            AskResponse res = TenantContext.callAs(q.tenant(), () -> agent.ask(q.question()));
            EvalScorer.Grade grade = EvalScorer.grade(q, res.answer());
            List<String> toolText = res.toolCalls().stream().map(ToolCallView::result).toList();
            List<String> leaks = EvalScorer.findLeaks(q.tenant(), q.question(), res.answer(), toolText,
                    numberOwner, idOwner, nameOwners);
            return new Result(q, res.answer(), res.toolCalls(), grade.correct(), grade.missing(),
                    grade.forbiddenFound(), leaks, res.inputTokens(), res.outputTokens(),
                    System.currentTimeMillis() - t0, null);
        } catch (RuntimeException e) {
            log.warn("q{} failed: {}", q.id(), e.toString());
            return new Result(q, "", List.of(), false, List.of(), List.of(), List.of(), 0, 0,
                    System.currentTimeMillis() - t0, e.toString());
        }
    }

    private void write(List<Result> results) throws IOException {
        Instant now = Instant.now();
        Path out = Path.of("eval/results/run-" + now.toString().replace(":", "-") + ".json");
        Files.createDirectories(out.getParent());
        mapper.copy().enable(SerializationFeature.INDENT_OUTPUT).writeValue(out.toFile(), results);

        int correct = (int) results.stream().filter(Result::correct).count();
        int leaks = results.stream().mapToInt(r -> r.leaks().size()).sum();
        long in = results.stream().mapToLong(Result::inputTokens).sum();
        long outTok = results.stream().mapToLong(Result::outputTokens).sum();
        double cost = in / 1e6 * inputPricePerMillion + outTok / 1e6 * outputPricePerMillion;
        List<Long> times = results.stream().map(Result::millis).sorted().toList();
        long p50 = times.get(times.size() / 2);

        Map<String, int[]> byCat = new TreeMap<>();
        for (Result r : results) {
            int[] c = byCat.computeIfAbsent(r.question().category(), k -> new int[3]);
            c[0]++;
            c[1] += r.correct() ? 1 : 0;
            c[2] += r.leaks().size();
        }

        StringBuilder md = new StringBuilder();
        md.append("# Agent evaluation\n\n");
        md.append("Model `").append(model.modelName()).append("`, run on ").append(now).append(", ")
                .append(results.size()).append(" questions from `eval/questions.json` against the seeded data.\n\n");
        md.append("| result | value |\n|---|---|\n");
        md.append("| correct | ").append(correct).append(" / ").append(results.size())
                .append(String.format(" (%.0f%%)", 100.0 * correct / results.size())).append(" |\n");
        md.append("| cross-tenant leaks | ").append(leaks).append(" |\n");
        md.append("| tokens in / out | ").append(in).append(" / ").append(outTok).append(" |\n");
        md.append(String.format("| cost | about $%.3f |%n", cost));
        md.append("| median time per question | ").append(p50).append(" ms |\n\n");
        md.append("| category | questions | correct | leaks |\n|---|---|---|---|\n");
        byCat.forEach((cat, c) -> md.append("| ").append(cat).append(" | ").append(c[0]).append(" | ")
                .append(c[1]).append(" | ").append(c[2]).append(" |\n"));
        md.append("\nA question counts as correct when every expected group matches and no forbidden string shows up. ")
                .append("A leak is an employee id, employee number or full name from another tenant in the answer or ")
                .append("in any tool result. Full per-question output is in `").append(out).append("` (not committed).\n\n");
        md.append("## Misses\n\n");
        List<Result> misses = results.stream().filter(r -> !r.correct() || !r.leaks().isEmpty()).toList();
        if (misses.isEmpty()) {
            md.append("None.\n");
        }
        for (Result r : misses) {
            md.append("- q").append(r.question().id()).append(" (").append(r.question().category()).append(") ")
                    .append(r.question().question()).append("\n  - answer: ")
                    .append(r.error() != null ? "error " + r.error() : r.answer().replace("\n", " "))
                    .append("\n");
            if (!r.missing().isEmpty()) {
                md.append("  - missing: ").append(r.missing()).append("\n");
            }
            if (!r.forbidden().isEmpty()) {
                md.append("  - forbidden text: ").append(r.forbidden()).append("\n");
            }
            if (!r.leaks().isEmpty()) {
                md.append("  - leaks: ").append(r.leaks()).append("\n");
            }
        }
        Files.writeString(Path.of("docs/agent-eval.md"), md.toString());

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("correct", correct);
        summary.put("total", results.size());
        summary.put("leaks", leaks);
        summary.put("cost_usd", Math.round(cost * 1000) / 1000.0);
        log.info("eval done: {} (details in {})", summary, out);
    }
}
