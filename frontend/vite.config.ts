import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// where the dev proxy sends /api, set PAYDAY_API if 8080 is taken
const api = process.env.PAYDAY_API ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      "/api": { target: api, changeOrigin: true },
    },
  },
});
