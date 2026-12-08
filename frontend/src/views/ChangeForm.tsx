import { useRef, useState, type FormEvent } from "react";
import type { Api, ChangeRequest, EmployeeView } from "../api";
import ErrorBox from "../ErrorBox";
import { formatDate, todayIso } from "../format";

interface Props {
  api: Api;
  employeeId: number;
  current: EmployeeView;
  onSaved: (saved: EmployeeView) => void;
}

// small form for a dated job change. empty fields keep what's there now
export default function ChangeForm({ api, employeeId, current, onSaved }: Props) {
  const [effectiveDate, setEffectiveDate] = useState(todayIso());
  const [title, setTitle] = useState("");
  const [department, setDepartment] = useState("");
  const [salary, setSalary] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [hint, setHint] = useState<string | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const titleRef = useRef<HTMLInputElement>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setDone(null);
    // button stays clickable, so say what's missing instead of silently doing nothing
    if (!title.trim() && !department.trim() && !salary.trim()) {
      setHint("Fill in a new title, department or salary. Empty fields keep the current value.");
      titleRef.current?.focus();
      return;
    }
    setHint(null);
    const body: ChangeRequest = { effectiveDate };
    if (title.trim()) body.title = title.trim();
    if (department.trim()) body.department = department.trim();
    if (salary.trim()) body.annualSalary = Number(salary);
    setSaving(true);
    setError(null);
    try {
      const saved = await api.applyChange(employeeId, body);
      setDone(`Saved. ${saved.title} in ${saved.department} from ${formatDate(saved.validFrom)}.`);
      setTitle("");
      setDepartment("");
      setSalary("");
      onSaved(saved);
    } catch (err) {
      setError(err);
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="panel" onSubmit={submit}>
      <h3>Record a change</h3>
      <div className="change-form">
        <label className="field">
          Effective date
          <input
            type="date"
            name="effectiveDate"
            autoComplete="off"
            required
            value={effectiveDate}
            onChange={(e) => setEffectiveDate(e.target.value)}
          />
        </label>
        <label className="field">
          Title
          <input
            ref={titleRef}
            name="title"
            autoComplete="off"
            value={title}
            placeholder={current.title ?? ""}
            onChange={(e) => setTitle(e.target.value)}
          />
        </label>
        <label className="field">
          Department
          <input
            name="department"
            autoComplete="off"
            value={department}
            placeholder={current.department ?? ""}
            onChange={(e) => setDepartment(e.target.value)}
          />
        </label>
        <label className="field">
          Annual salary
          <input
            type="number"
            name="annualSalary"
            autoComplete="off"
            inputMode="decimal"
            min="0"
            step="0.01"
            value={salary}
            placeholder={current.annualSalary === null ? "" : String(current.annualSalary)}
            onChange={(e) => setSalary(e.target.value)}
          />
        </label>
        <button type="submit" disabled={saving}>
          {saving ? "Saving…" : "Save change"}
        </button>
      </div>
      <ErrorBox error={error} />
      {/* always in the page so screen readers pick up the message when it appears */}
      <div role="status">
        {hint && <div className="note">{hint}</div>}
        {done && <div className="success">{done}</div>}
      </div>
    </form>
  );
}
