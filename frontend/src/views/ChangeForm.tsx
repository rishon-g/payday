import { useState, type FormEvent } from "react";
import type { Api, ChangeRequest, EmployeeView } from "../api";
import ErrorBox from "../ErrorBox";
import { todayIso } from "../format";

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
  const [done, setDone] = useState<string | null>(null);

  const nothingToChange = !title.trim() && !department.trim() && !salary.trim();

  async function submit(e: FormEvent) {
    e.preventDefault();
    const body: ChangeRequest = { effectiveDate };
    if (title.trim()) body.title = title.trim();
    if (department.trim()) body.department = department.trim();
    if (salary.trim()) body.annualSalary = Number(salary);
    setSaving(true);
    setError(null);
    setDone(null);
    try {
      const saved = await api.applyChange(employeeId, body);
      setDone(`Saved. ${saved.title} in ${saved.department} from ${saved.validFrom}.`);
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
          <input type="date" required value={effectiveDate} onChange={(e) => setEffectiveDate(e.target.value)} />
        </label>
        <label className="field">
          Title
          <input value={title} placeholder={current.title ?? ""} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <label className="field">
          Department
          <input
            value={department}
            placeholder={current.department ?? ""}
            onChange={(e) => setDepartment(e.target.value)}
          />
        </label>
        <label className="field">
          Annual salary
          <input
            type="number"
            min="0"
            step="0.01"
            value={salary}
            placeholder={current.annualSalary === null ? "" : String(current.annualSalary)}
            onChange={(e) => setSalary(e.target.value)}
          />
        </label>
        <button type="submit" disabled={saving || nothingToChange}>
          {saving ? "Saving..." : "Save change"}
        </button>
      </div>
      <ErrorBox error={error} />
      {done && <div className="success">{done}</div>}
    </form>
  );
}
