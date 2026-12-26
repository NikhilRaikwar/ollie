import { createFileRoute } from "@tanstack/react-router";
import { PolicyPage } from "@/components/policy-page";
import { siteSeo } from "@/lib/site-seo";

export const Route = createFileRoute("/terms")({
  head: () => siteSeo("/terms", "Terms and conditions — Ollie", "Read the MIT license, acceptable use and user control terms for Ollie."),
  component: () => <PolicyPage page="terms"/>,
});
