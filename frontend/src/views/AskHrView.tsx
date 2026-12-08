import { useState, type FormEvent, type KeyboardEvent } from "react";
import type { AgentAnswer, Api } from "../api";
import { ApiError } from "../api";
import ErrorBox from "../ErrorBox";

interface Turn {
  question: string;
  answer?: AgentAnswer;
  error?: unknown;
}

const EXAMPLES = [
  "What was Maya Patel's salary on 2026-05-01?",
  "Who reports to Jordan Reyes?",
  "How much PTO does Alex Kim have left?",
];

export default function AskHrView({ api }: { api: Api }) {
  const [question, setQuestion] = useState("");
  const [turns, setTurns] = useState<Turn[]>([]);
  const [asking, setAsking] = useState(false);

  async function ask(e?: FormEvent) {
    e?.preventDefault();
    const q = question.trim();
    if (!q || asking) return;
    setAsking(true);
    setQuestion("");
    // newest on top
    setTurns((t) => [{ question: q }, ...t]);
    try {
      const answer = await api.ask(q);
      setTurns((t) => [{ question: q, answer }, ...t.slice(1)]);
    } catch (err) {
      setTurns((t) => [{ question: q, error: err }, ...t.slice(1)]);
    } finally {
      setAsking(false);
    }
  }

  // cmd/ctrl + enter sends, plain enter makes a new line
  function onKey(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) ask();
  }

  return (
    <div className="chat">
      <form className="panel" onSubmit={ask}>
        <h3>Ask HR</h3>
        <p className="muted" style={{ marginTop: 0 }}>
          Ask a question about people in this tenant. The agent looks things up with the same API this page uses.
          Each question is a paid model call, so keep it to real questions.
        </p>
        <textarea
          name="question"
          aria-label="Question for HR"
          aria-describedby="ask-shortcut"
          autoComplete="off"
          placeholder="Ask about titles, pay, PTO or who reports to whom…"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={onKey}
        />
        <div className="row" style={{ justifyContent: "space-between", marginTop: 8 }}>
          <div className="examples">
            {EXAMPLES.map((ex) => (
              <button key={ex} type="button" className="secondary" onClick={() => setQuestion(ex)}>
                {ex}
              </button>
            ))}
          </div>
          <div className="row" style={{ gap: 8 }}>
            <span id="ask-shortcut" className="muted kbd-hint">
              ⌘/Ctrl&nbsp;+&nbsp;Enter to send
            </span>
            <button type="submit" disabled={asking || !question.trim()}>
              {asking ? "Thinking…" : "Ask"}
            </button>
          </div>
        </div>
      </form>

      {turns.map((t, i) => (
        <div key={turns.length - i} className="message">
          <div className="message question">
            <strong>Q:</strong> {t.question}
          </div>
          {/* each answer area is a live region, so the reply gets read out when it lands */}
          <div style={{ marginTop: 10 }} role="status" aria-live="polite">
            {!t.answer && !t.error && <span className="muted">Waiting for the agent…</span>}
            {t.error !== undefined && <AskError error={t.error} />}
            {t.answer && <Answer answer={t.answer} />}
          </div>
        </div>
      ))}
    </div>
  );
}

function Answer({ answer }: { answer: AgentAnswer }) {
  return (
    <>
      <div className="answer">{answer.answer}</div>
      {answer.toolCalls.length > 0 && (
        <>
          <h3 style={{ marginTop: 14 }}>Tool calls ({answer.toolCalls.length})</h3>
          <ul className="tool-calls">
            {answer.toolCalls.map((c, i) => (
              <li key={i}>
                <div className="row" style={{ gap: 8 }}>
                  <code>{c.name}</code>
                  <span className={c.ok ? "badge ok" : "badge bad"}>{c.ok ? "ok" : "failed"}</span>
                </div>
                <pre>{JSON.stringify(c.input, null, 2)}</pre>
              </li>
            ))}
          </ul>
        </>
      )}
      <div className="meta">
        {answer.model} · {answer.iterations} {answer.iterations === 1 ? "step" : "steps"} · {answer.inputTokens} in /{" "}
        {answer.outputTokens} out tokens
      </div>
    </>
  );
}

// 503 means the server has no api key for the agent, 404 means the endpoint isn't deployed
function AskError({ error }: { error: unknown }) {
  if (error instanceof ApiError && error.status === 503) {
    return (
      <div className="note">
        Ask HR is turned off on this server because the agent has no API key configured. Ask whoever runs the
        backend to set one, then try again.
        {error.problem.detail && <div className="muted" style={{ marginTop: 4 }}>{error.problem.detail}</div>}
      </div>
    );
  }
  if (error instanceof ApiError && error.status === 404) {
    return <div className="note">This backend doesn't have the Ask HR endpoint yet.</div>;
  }
  return <ErrorBox error={error} />;
}
