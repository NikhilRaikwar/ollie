import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { tanstackStart } from "@tanstack/react-start/plugin/vite";
import { nitro } from "nitro/vite";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [tanstackStart(), nitro({ renderer: false }), react(), tailwindcss()],
  resolve: { tsconfigPaths: true },
  build: { rolldownOptions: { checks: { pluginTimings: false } } },
});
