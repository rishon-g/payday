// tiny fetch wrapper. every call sends X-Tenant-Id and turns problem details into ApiError

export interface Problem {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  code?: string;
}

export class ApiError extends Error {
  status: number;
  problem: Problem;

  constructor(status: number, problem: Problem) {
    super(problem.detail || problem.title || `request failed with status ${status}`);
    this.status = status;
    this.problem = problem;
  }
}

export interface EmployeeSummary {
  id: number;
  employeeNumber: string;
  firstName: string;
  lastName: string;
  email: string;
  managerId: number | null;
}

export interface EmployeeView extends EmployeeSummary {
  hireDate: string;
  asOf: string;
  title: string | null;
  department: string | null;
  annualSalary: number | null;
  validFrom: string | null;
  validTo: string | null;
}

export interface Version {
  id: number;
  title: string;
  department: string;
  annualSalary: number;
  validFrom: string;
  validTo: string;
}

export interface PtoBalance {
  employeeId: number;
  asOf: string;
  accrued: number;
  used: number;
  adjusted: number;
  balance: number;
}

export interface ChangeRequest {
  effectiveDate: string;
  title?: string;
  department?: string;
  annualSalary?: number;
}

export interface PayrollRun {
  id: number;
  period: string;
  status: string;
  employeeCount: number;
  totalGross: number;
  startedAt: string | null;
  completedAt: string | null;
  idempotencyKey: string | null;
}

export interface Payslip {
  id: number;
  employeeId: number;
  employeeNumber: string;
  firstName: string;
  lastName: string;
  period: string;
  grossPay: number;
  daysPaid: number;
}

export interface ToolCall {
  name: string;
  input: unknown;
  ok: boolean;
}

export interface AgentAnswer {
  answer: string;
  toolCalls: ToolCall[];
  model: string;
  iterations: number;
  inputTokens: number;
  outputTokens: number;
}

// what a raw call gives back, status is handy for 200 vs 201
export interface Result<T> {
  status: number;
  data: T;
}

async function request<T>(
  tenantId: number,
  method: string,
  path: string,
  body?: unknown,
  extraHeaders: Record<string, string> = {},
  signal?: AbortSignal,
): Promise<Result<T>> {
  const headers: Record<string, string> = {
    "X-Tenant-Id": String(tenantId),
    Accept: "application/json, application/problem+json",
    ...extraHeaders,
  };
  if (body !== undefined) headers["Content-Type"] = "application/json";

  let res: Response;
  try {
    res = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    });
  } catch (e) {
    if ((e as Error).name === "AbortError") throw e;
    throw new ApiError(0, { title: "Network error", detail: "could not reach the server, is the backend running?" });
  }

  const text = await res.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = null;
    }
  }

  if (!res.ok) {
    const problem: Problem =
      parsed && typeof parsed === "object" ? (parsed as Problem) : { status: res.status, title: res.statusText };
    // the vite proxy gives a bare 500/502 when the backend is down
    if (!problem.detail && (res.status === 502 || res.status === 504 || (res.status === 500 && !text))) {
      problem.detail = "could not reach the server, is the backend running?";
    }
    throw new ApiError(res.status, problem);
  }
  return { status: res.status, data: parsed as T };
}

// the api bound to one tenant so views don't have to pass it around
export function makeApi(tenantId: number) {
  const get = <T,>(path: string, signal?: AbortSignal) =>
    request<T>(tenantId, "GET", path, undefined, {}, signal).then((r) => r.data);

  return {
    searchEmployees: (q: string, signal?: AbortSignal) =>
      get<EmployeeSummary[]>(`/api/employees?q=${encodeURIComponent(q)}&limit=20`, signal),
    employee: (id: number, asOf: string, signal?: AbortSignal) =>
      get<EmployeeView>(`/api/employees/${id}?asOf=${asOf}`, signal),
    history: (id: number, signal?: AbortSignal) => get<Version[]>(`/api/employees/${id}/history`, signal),
    pto: (id: number, asOf: string, signal?: AbortSignal) =>
      get<PtoBalance>(`/api/employees/${id}/pto?asOf=${asOf}`, signal),
    reports: (id: number, signal?: AbortSignal) => get<EmployeeSummary[]>(`/api/employees/${id}/reports`, signal),
    applyChange: (id: number, change: ChangeRequest) =>
      request<EmployeeView>(tenantId, "POST", `/api/employees/${id}/changes`, change).then((r) => r.data),

    runs: (signal?: AbortSignal) => get<PayrollRun[]>(`/api/payroll-runs`, signal),
    runPayroll: (period: string) =>
      request<PayrollRun>(tenantId, "POST", "/api/payroll-runs", { period }, {
        "Idempotency-Key": crypto.randomUUID(),
      }),
    payslips: (runId: number, signal?: AbortSignal) =>
      get<Payslip[]>(`/api/payroll-runs/${runId}/payslips?limit=1000`, signal),

    ask: (question: string) =>
      request<AgentAnswer>(tenantId, "POST", "/api/agent/ask", { question }).then((r) => r.data),
  };
}

export type Api = ReturnType<typeof makeApi>;

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) return e.message;
  if (e instanceof Error) return e.message;
  return String(e);
}

export function isAbort(e: unknown): boolean {
  return e instanceof Error && e.name === "AbortError";
}
