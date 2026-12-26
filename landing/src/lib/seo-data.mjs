export const siteUrl = "https://ollie.nikhilraikwar.me";
export const releaseUrl = "https://github.com/NikhilRaikwar/ollie/releases/latest";
export const bannerUrl = siteUrl + "/assets/ollie-og-banner.jpg";
export const homeTitle = "Ollie — Voice-First Android Helper for Indian Languages";
export const homeDescription = "Ollie is an open-source Android voice companion for India. Ask for help with everyday phone tasks or use Scan & Explain to understand a document.";

/** @param {{ faqs: string[][], installSteps: { name: string, text: string }[], featureList: string[] }} content */
export function homeGraph(content) {
  return {
    "@context": "https://schema.org",
    "@graph": [
      {
        "@type": "SoftwareApplication",
        "@id": siteUrl + "/#ollie",
        name: "Ollie",
        description: homeDescription,
        url: siteUrl + "/",
        operatingSystem: "Android",
        applicationCategory: "UtilitiesApplication",
        offers: { "@type": "Offer", price: "0", priceCurrency: "INR" },
        downloadUrl: releaseUrl,
        featureList: content.featureList,
        inLanguage: ["hi", "ta", "te", "mr", "bn", "gu", "kn", "ml", "en"],
        image: bannerUrl,
      },
      {
        "@type": "FAQPage",
        "@id": siteUrl + "/#faq",
        mainEntity: content.faqs.map(([question, answer]) => ({
          "@type": "Question",
          name: question,
          acceptedAnswer: { "@type": "Answer", text: answer },
        })),
      },
      {
        "@type": "HowTo",
        "@id": siteUrl + "/#install",
        name: "Install and start Ollie on Android",
        step: content.installSteps.map((step) => ({
          "@type": "HowToStep",
          name: step.name,
          text: step.text,
        })),
      },
    ],
  };
}

/** @param {unknown} value */
export function safeJson(value) {
  return JSON.stringify(value).replace(/</g, "\\u003c");
}
