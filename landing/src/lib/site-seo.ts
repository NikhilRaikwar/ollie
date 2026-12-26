import { bannerUrl, siteUrl } from "./seo-data.mjs";

export function siteSeo(path: string, title: string, description: string) {
  const url = siteUrl + path;
  return {
    meta: [
      { title },
      { name: "description", content: description },
      { property: "og:type", content: "website" },
      { property: "og:url", content: url },
      { property: "og:title", content: title },
      { property: "og:description", content: description },
      { property: "og:image", content: bannerUrl },
      { property: "og:image:width", content: "1200" },
      { property: "og:image:height", content: "630" },
      { property: "og:image:type", content: "image/jpeg" },
      { property: "og:image:alt", content: "Ollie, a sky-blue plush companion in a meadow" },
      { property: "og:site_name", content: "Ollie" },
      { name: "twitter:card", content: "summary_large_image" },
      { name: "twitter:title", content: title },
      { name: "twitter:description", content: description },
      { name: "twitter:image", content: bannerUrl },
    ],
    links: [{ rel: "canonical", href: url }],
  };
}
