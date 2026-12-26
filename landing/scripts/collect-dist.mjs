import { access, cp, copyFile, mkdir } from "node:fs/promises";
import { fileURLToPath } from "node:url";

const path = (relative) => fileURLToPath(new URL(relative, import.meta.url));
await mkdir(path("../dist/"), { recursive: true });
const output = ["../.output/public/", "../.vercel/output/static/", "../public/"];
for (const candidate of output) {
  try {
    await access(path(candidate));
  } catch {
    continue;
  }
  await cp(path(candidate), path("../dist/"), { recursive: true, force: true });
  break;
}
await copyFile(path("../index.html"), path("../dist/index.html"));
