import { ApiError } from "./api";

// shows the detail from a problem response, plus the code if there is one
export default function ErrorBox({ error }: { error: unknown }) {
  if (!error) return null;
  let title = "Something went wrong";
  let detail = String(error);
  let code: string | undefined;
  if (error instanceof ApiError) {
    title = error.problem.title || title;
    detail = error.message;
    code = error.problem.code;
    if (error.status) title = `${title} (${error.status})`;
  } else if (error instanceof Error) {
    detail = error.message;
  }
  return (
    <div className="error" role="alert">
      <strong>{title}</strong>
      <span>{detail}</span>
      {code && <code className="error-code">{code}</code>}
    </div>
  );
}
