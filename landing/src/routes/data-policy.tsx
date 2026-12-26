import { createFileRoute } from "@tanstack/react-router";
import { PolicyPage } from "@/components/policy-page";
import { siteSeo } from "@/lib/site-seo";

export const Route = createFileRoute("/data-policy")({
  head: () => siteSeo("/data-policy", "Data policy — Ollie", "See why Ollie requests Android permissions and how selected data is processed."),
  component: () => <PolicyPage page="data"/>,
});
