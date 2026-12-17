import { configureApi } from "@tradedash/core";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./app/App";
import "./index.css";

// Same origin: Vite (dev) and nginx (Docker) proxy /api to the backend.
configureApi({ baseUrl: import.meta.env.VITE_API_BASE_URL ?? "" });

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
