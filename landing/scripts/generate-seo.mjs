import { readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { homeGraph, homeTitle, homeDescription, siteUrl, bannerUrl, releaseUrl, safeJson } from "../src/lib/seo-data.mjs";

const content = JSON.parse(await readFile(new URL("../content/site-content.json", import.meta.url), "utf8"));
const escape = (value) => String(value).replace(/[&<>"']/g, (char) => ({
  "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
})[char]);
const e = escape;
const meta = (key, value, property = false) => `  <meta ${property ? "property" : "name"}="${e(key)}" content="${e(value)}">`;
const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${e(homeTitle)}</title>
${meta("description", homeDescription)}
${meta("theme-color", "#FFFBF5")}
  <link rel="canonical" href="${siteUrl}/">
  <link rel="icon" href="/favicon.png" type="image/png">
${[
  ["og:type", "website"], ["og:url", siteUrl + "/"], ["og:title", homeTitle],
  ["og:description", homeDescription], ["og:image", bannerUrl],
  ["og:image:width", "1200"], ["og:image:height", "630"], ["og:image:type", "image/jpeg"],
  ["og:image:alt", "Ollie, a sky-blue plush companion in a meadow"], ["og:site_name", "Ollie"],
].map(([key, value]) => meta(key, value, true)).join("\n")}
${[["twitter:card", "summary_large_image"], ["twitter:title", homeTitle], ["twitter:description", homeDescription], ["twitter:image", bannerUrl]].map(([key, value]) => meta(key, value)).join("\n")}
  <script type="application/ld+json">${safeJson(homeGraph(content))}</script>
</head>
<body>
  <header><a href="/">Ollie</a><nav aria-label="Main navigation"><a href="#how-it-works">How it works</a> · <a href="#features">Features</a> · <a href="#safety">Safety</a> · <a href="#faq">FAQ</a></nav></header>
  <main>
    <section><h1>Your own little phone helper.</h1><p>${e(homeDescription)}</p><a href="${releaseUrl}">Download APK</a>
      <details><summary>How to install APK on Android</summary><ol>${content.installSteps.map((step) => `<li><strong>${e(step.name)}</strong> — ${e(step.text)}</li>`).join("")}</ol></details>
      <img src="/assets/ollie-meadow.png" width="2160" height="720" fetchpriority="high" alt="Ollie friends in a flower-filled meadow">
    </section>
    <section id="how-it-works"><h2>How it works</h2><p>Tap Ollie, speak your goal and follow the next step. Review sensitive actions before confirming.</p></section>
    <section id="features"><h2>Leave it with Ollie</h2><p>Ask in Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam or English, including mixed speech.</p>
      <ul>${content.featureList.map((feature) => `<li>${e(feature)}</li>`).join("")}</ul>
    </section>
    <section id="safety"><h2>You stay in control</h2><p>Ollie asks before sensitive actions. Review the details yourself and stop a task whenever you need to.</p></section>
    <section id="faq"><h2>A little more about Ollie</h2>${content.faqs.map(([question, answer]) => `<details><summary>${e(question)}</summary><p>${e(answer)}</p></details>`).join("")}</section>
  </main>
  <footer><a href="/privacy">Privacy policy</a> · <a href="/terms">Terms</a> · <a href="/data-policy">Data policy</a> · <a href="/accessibility-disclosure">Accessibility disclosure</a></footer>
</body>
</html>
`;
await writeFile(fileURLToPath(new URL("../index.html", import.meta.url)), html);
