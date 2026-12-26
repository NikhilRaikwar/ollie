import { createFileRoute } from "@tanstack/react-router";
import { PolicyPage } from "@/components/policy-page";
import { siteSeo } from "@/lib/site-seo";

export const Route = createFileRoute("/privacy")({
  head: () => siteSeo("/privacy", "Privacy policy — Ollie", "Learn how Ollie processes voice, screen context and documents and how to manage local history."),
  component: () => <PolicyPage page="privacy"/>,
});
