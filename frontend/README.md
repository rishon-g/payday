# PayDay admin UI

A small React admin page for the PayDay API. It's built with Vite, React and TypeScript, with plain CSS and no UI kit. The only runtime dependencies are `react` and `react-dom`.

## Running it

Start MySQL and the backend first (from the repo root):

```sh
docker compose up -d
./mvnw -q -DskipTests package && java -jar target/payday.jar
```

Then in this folder:

```sh
npm install
npm run dev
```

Open http://localhost:5173. The dev server proxies `/api` to `http://localhost:8080`. If the backend runs on another port, set `PAYDAY_API`:

```sh
java -jar target/payday.jar --server.port=8090
PAYDAY_API=http://localhost:8090 npm run dev
```

Other scripts:

- `npm run build` type checks and builds into `dist/`
- `npm run typecheck` runs `tsc --noEmit` only

## What's in it

The header has the tenant picker (ids 1 to 25, tenant 1 is Acme Robotics). Every request sends `X-Tenant-Id`, and switching tenants resets all three views.

Employee timeline (`#timeline`): search for someone, then pick them. Their job history is drawn as segments on a timeline. Moving the as-of date (date input, slider, or clicking a segment) highlights the active version and reloads the as-of view and PTO balance. Direct reports and the manager link are clickable. There's also a form to record a dated change, and business rule errors (422) show up under it.

Payroll (`#payroll`): pick a month and hit Run payroll. Each click sends a new `Idempotency-Key`. A 201 means a new run, and a 200 means that month already ran, so the page says so and shows the old run. Clicking a past run loads its payslips with totals.

Ask HR (`#ask`): ask the HR agent a question. The answer shows up with the list of tool calls the agent made. If the backend returns 503 (no API key set) the page shows a short note in place of an error. Every question costs a model call, so don't spam it.

API errors come back as problem details, and the page shows the `detail` text plus the `code` when there is one.

## Files

- `src/api.ts` fetch wrapper, types and one function per endpoint
- `src/App.tsx` header, tenant picker and tabs
- `src/views/` one file per view, plus the timeline and change form
- `src/styles.css` all the styling

Screenshots are in `../docs/screenshots/`.
