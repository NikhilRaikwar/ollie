import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { homeGraph } from "../src/lib/seo-data.mjs";

const content = JSON.parse(await readFile(new URL("../content/site-content.json", import.meta.url), "utf8"));
const graph = homeGraph(content);
function checkHome(html, label) {
  assert.equal((html.match(/<h1[ >]/g) || []).length, 1, label + " needs one h1");
  assert.equal((html.match(/rel="canonical"/g) || []).length, 1, label + " needs one canonical");
  assert.match(html, /<title>Ollie — Voice-First Android Helper for Indian Languages<\/title>/);
  assert.match(html, /property="og:image" content="https:\/\/ollie\.nikhilraikwar\.me\/assets\/ollie-og-banner\.jpg"/);
  assert.match(html, /property="og:image:width" content="1200"/);
  assert.match(html, /property="og:image:height" content="630"/);
  assert.match(html, /property="og:image:type" content="image\/jpeg"/);
  assert.match(html, /name="twitter:image" content="https:\/\/ollie\.nikhilraikwar\.me\/assets\/ollie-og-banner\.jpg"/);
  assert.match(html, /name="twitter:card" content="summary_large_image"/);
  const scripts = [...html.matchAll(/<script\b[^>]*type="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/g)];
  assert.equal(scripts.length, 1, label + " needs one JSON-LD script");
  assert.deepEqual(JSON.parse(scripts[0][1]), graph);
  for (const [question] of content.faqs) assert.ok(html.includes(question), label + " missing " + question);
  console.log(label + " HTML and structured data OK");
}
checkHome(await readFile(new URL("../dist/index.html", import.meta.url), "utf8"), "dist");
for (const file of ["robots.txt", "sitemap.xml", "llms.txt"]) {
  const body = await readFile(new URL("../dist/" + file, import.meta.url), "utf8");
  assert.ok(body.includes("https://ollie.nikhilraikwar.me/"), file + " missing site URL");
  console.log("dist/" + file + " OK");
}
if (process.env.SEO_TEST_URL) {
  const base = process.env.SEO_TEST_URL;
  for (const path of ["/", "/privacy", "/terms", "/data-policy", "/accessibility-disclosure", "/robots.txt", "/sitemap.xml", "/llms.txt"]) {
    const response = await fetch(base + path);
    assert.equal(response.status, 200, path);
    const html = await response.text();
    if (path === "/") {
      checkHome(html, "SSR");
      assert.match(html, /class="sim-phone sim-phase-home"/, "SSR missing Android preview");
      assert.match(html, /Start preview/, "SSR missing preview controls");
      assert.match(html, /class="site-header"/, "SSR missing site navigation");
      assert.match(html, /How to install APK on Android/, "SSR missing install guide");
      assert.ok(html.indexOf('application/ld+json') < html.indexOf("</head>"), "JSON-LD must be in head");
    }
    else if (!path.includes(".")) {
      assert.match(html, /rel="canonical"/);
      assert.ok(html.includes("<h1"), path + " missing heading");
    }
    console.log("HTTP 200 " + path);
  }
}
