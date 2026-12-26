import { spawn } from "node:child_process";
import { once } from "node:events";

const server = spawn(process.execPath, [".output/server/index.mjs"], {
  env: { ...process.env, PORT: "4187", HOST: "127.0.0.1" },
  stdio: ["ignore", "pipe", "pipe"],
});
let output = "";
server.stderr.on("data", (chunk) => { output += chunk; });
try {
  const ready = new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new Error("Preview did not start: " + output)), 15000);
    server.stdout.on("data", (chunk) => {
      output += chunk;
      if (output.includes("Listening on")) { clearTimeout(timeout); resolve(); }
    });
    server.once("exit", (code) => { clearTimeout(timeout); reject(new Error("Preview exited " + code + ": " + output)); });
  });
  await ready;
  const test = spawn(process.execPath, ["scripts/check-seo.mjs"], {
    env: { ...process.env, SEO_TEST_URL: "http://127.0.0.1:4187" },
    stdio: "inherit",
  });
  const [code] = await once(test, "exit");
  if (code !== 0) process.exitCode = code || 1;
} finally {
  server.kill();
}
