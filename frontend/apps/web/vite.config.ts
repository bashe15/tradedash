import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// In dev, /api goes to the Ktor backend; in Docker, nginx does the same.
export default defineConfig({
  plugins: [react(), tailwindcss()],
  // The dashboard chunk carries both charting libraries (~170 kB gzip); it is loaded only on that page.
  build: { chunkSizeWarningLimit: 700 },
  server: {
    port: 5173,
    proxy: {
      "/api": { target: process.env.VITE_API_PROXY ?? "http://localhost:8080", changeOrigin: true },
    },
  },
});
