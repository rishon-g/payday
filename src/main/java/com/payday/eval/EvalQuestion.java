package com.payday.eval;

import java.util.List;

/** one row of eval/questions.json */
public record EvalQuestion(int id, long tenant, String category, String question,
                           List<List<String>> expect, List<String> forbid) {
}
