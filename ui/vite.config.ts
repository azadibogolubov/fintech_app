import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// /api/* is proxied to the Java service so the browser never needs CORS.
export default defineConfig({
  plugins: [react()],
  server: { proxy: { "/api": { target: "http://localhost:8080", rewrite: p => p.replace(/^\/api/, "") } } },
});
