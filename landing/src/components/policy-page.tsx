import { SiteFooter, SiteHeader, policies } from "@/components/site-chrome";

const content = {
  privacy: {
    title: "Privacy policy",
    intro: "How Ollie handles the information you choose to share.",
    sections: [
      ["Voice requests", "Optional hands-free mode listens for up to eight seconds after replies. Phone state access helps pause listening during calls. Tap Stop to end the session. Up to four short turns may accompany a request. When you tap the floating Ollie bubble, the app records a short request and sends it over HTTPS to the Ollie backend. Sarvam Saaras transcribes it, Sarvam 105B plans the next step, and Bulbul can speak the reply."],
      ["Screen context", "When you ask for help in another app, Ollie can send a compact snapshot of visible controls to the backend. Fields identified by Android as private are redacted where possible. Ollie does not continuously monitor the screen."],
      ["Documents", "Images and PDFs you select for Scan & Explain are sent to the backend and Sarvam Document AI for processing. Sarvam retains uploaded documents and results for 45 days by default. Avoid uploading information you do not want processed by these services."],
      ["Storage and choices", "Recent activity titles are stored on your device and can be cleared in Settings. Ollie does not sell personal data or show ads. Service providers may retain request data under their own policies. You can stop using the app or revoke permissions in Android settings."],
    ],
  },
  terms: {
    title: "Terms and conditions",
    intro: "The terms for using Ollie and its open-source software.",
    sections: [
      ["Open source", "Ollie is released under the MIT License. The software is provided without warranty. The repository contains the full license and source code."],
      ["Your control", "Ollie can suggest steps and interact with visible controls when asked. Review the confirmation before sending messages or posts, or submitting forms. Payments and deletion stay manual. You are responsible for the actions you approve."],
      ["Acceptable use", "Use Ollie lawfully on devices and accounts you are authorized to use. Do not use it to deceive others or access information without permission."],
      ["Important decisions", "Ollie can make mistakes. Check important dates, amounts and instructions against the original source. Scan & Explain does not provide professional legal, medical or financial advice."],
    ],
  },
  data: {
    title: "Data and permissions policy",
    intro: "A clear guide to the permissions and services Ollie uses.",
    sections: [
      ["Microphone", "RECORD_AUDIO captures a short voice request after you tap Ollie. Recording stops before playback or task execution."],
      ["Display over apps", "SYSTEM_ALERT_WINDOW shows the floating Ollie bubble and confirmation controls over other apps."],
      ["Accessibility", "The Accessibility service reads visible controls and performs steps you request. See the accessibility disclosure for details."],
      ["Internet", "INTERNET connects the app to the Ollie backend over HTTPS. The backend sends voice, selected documents and relevant screen context to Sarvam services for the requested processing."],
      ["Camera and files", "Android's camera and document picker let you select an image or PDF for a scan. Ollie does not request broad storage access."],
      ["Retention and deletion", "Clear local activity in Settings. Sarvam Document AI retains uploaded documents and results for 45 days by default. Clearing local history does not delete provider-held documents."],
    ],
  },
  accessibility: {
    title: "Accessibility disclosure",
    intro: "What the Ollie screen helper can see and do.",
    sections: [
      ["Why it is needed", "After you tap Ollie and ask for help, the Accessibility service can read visible screen controls and perform steps such as tapping a button, entering a search, or scrolling."],
      ["When it runs", "Ollie reads a compact snapshot during a requested task. It does not continuously monitor your screen. You can stop a task with the Stop control or disable the service in Android Accessibility settings."],
      ["Sensitive actions", "Ollie asks for your confirmation before sending messages or posts, paying, submitting forms, using verification codes or deleting data. It does not need your passwords or OTPs for its own service."],
      ["Your choice", "You can use voice and document explanations without enabling screen control. To enable it, review the in-app disclosure and continue to Android Accessibility settings. You can revoke access at any time."],
    ],
  },
} as const;

export function PolicyPage({ page }: { page: keyof typeof content }) {
  const item = content[page];
  return <div className="ollie-page">
    <SiteHeader/>
    <main className="policy-page content-width">
      <a className="back-link" href="/">← Back to Ollie</a>
      <h1>{item.title}</h1><p className="policy-intro">{item.intro}</p>
      <article>{item.sections.map(([title, text]) => <section key={title}><h2>{title}</h2><p>{text}</p></section>)}</article>
      <nav className="policy-links" aria-label="Related policies">{policies.map(([href, label]) => <a key={href} href={href}>{label}</a>)}</nav>
    </main>
    <SiteFooter/>
  </div>;
}
