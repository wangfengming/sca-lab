import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// 前端开发服务器：/api 与 /provider 反向代理到 Spring Cloud Gateway(18000)
export default defineConfig({
  plugins: [react()],
  server: {
    port: 15173,
    strictPort: true,
    proxy: {
      "/api": { target: "http://127.0.0.1:18000", changeOrigin: true },
      "/provider": { target: "http://127.0.0.1:18000", changeOrigin: true },
    },
  },
});
