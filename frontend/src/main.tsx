import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import App from "./App";
import type { Api } from "./api";
import "./styles.css";
import "./themes.css";

// mock mode loads the fake api lazily, MODE is fixed at build time so a normal build never pulls it in
async function start() {
  let mockApi: ((tenantId: number) => Api) | undefined;
  if (import.meta.env.MODE === "mock") {
    mockApi = (await import("./mock")).makeMockApi;
  }
  createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <App mockApi={mockApi} />
    </StrictMode>,
  );
}

start();
