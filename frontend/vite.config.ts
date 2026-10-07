import react from "@vitejs/plugin-react";
import { defineConfig, loadEnv } from "vite";

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "API_PROXY_");
  return {
    plugins: [react()],
    server: {
      host: "localhost",
      port: 5173,
      proxy: {
        "/api": {
          target: env.API_PROXY_TARGET || "http://localhost:8080",
          changeOrigin: true,
          configure(proxy) {
            proxy.on("proxyReq", (proxyReq, req) => {
              // Local same-origin requests reach BE like the deployed API proxy.
              // Preserve foreign origins and cross-site metadata for BE rejection.
              const origin = req.headers.origin;
              if (origin === `http://${req.headers.host}`
                  && /^http:\/\/(localhost|127\.0\.0\.1|\[::1\]):\d+$/.test(origin)
                  && req.headers["sec-fetch-site"] !== "cross-site") {
                proxyReq.removeHeader("origin");
              }
            });
          },
        },
      },
    },
  };
});
