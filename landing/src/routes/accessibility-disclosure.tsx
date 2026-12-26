import { createFileRoute } from "@tanstack/react-router";
import { PolicyPage } from "@/components/policy-page";
import { siteSeo } from "@/lib/site-seo";

export const Route = createFileRoute("/accessibility-disclosure")({
  head: () => siteSeo("/accessibility-disclosure", "Accessibility disclosure — Ollie", "Learn when Ollie reads visible Android controls, what it can do and how to revoke access."),
  component: () => <PolicyPage page="accessibility"/>,
});
