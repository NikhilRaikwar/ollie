import { createFileRoute } from "@tanstack/react-router";
import { useState } from "react";
import { ArrowRight, ArrowDown, Mic, Smartphone, ScanLine, AlarmClock, ShieldCheck, Compass, Sparkles, Volume2, MessageCircle } from "lucide-react";
import { Dialog, DialogContent, DialogTitle, DialogDescription } from "@/components/ui/dialog";
import { DownloadLink, InstallGuide, SiteFooter, SiteHeader, plushUrl } from "@/components/site-chrome";
import { PhoneDemo } from "@/components/phone-simulation";
import content from "../../content/site-content.json";
import { homeGraph, homeTitle, homeDescription, safeJson } from "@/lib/seo-data.mjs";
import { siteSeo } from "@/lib/site-seo";

const { faqs } = content;

const features = [
  { title: "Indian languages", subtitle: "Auto-detect voice", icon: Volume2, color: "blue", detail: "Speak in Hindi, Hinglish, Tamil, Marathi and other supported Indian languages. Ollie detects the language of your request and responds in it." },
  { title: "Works over any app", subtitle: "Your floating helper", icon: Smartphone, color: "pink", detail: "Tap the floating Ollie bubble to ask for help with a visible screen. Some apps and protected screens may limit what Accessibility can read." },
  { title: "Scan & Explain", subtitle: "For everyday documents", icon: ScanLine, color: "lilac", detail: "Choose a photo or PDF of a bill, notice, form or label. Ollie can explain it, highlight dates and amounts, and suggest a next step." },
  { title: "Safety & confirmation", subtitle: "You approve risky steps", icon: ShieldCheck, color: "peach", detail: "Ollie asks before sending, paying, submitting or deleting. Check the recipient and amount yourself. Ollie cannot guarantee that a payment or message is safe." },
  { title: "Show Me", subtitle: "Guided help", icon: Compass, color: "green", detail: "Ask Ollie how to do something and get a spoken explanation or help with the next visible control. Stop the task at any time." },
  { title: "Stops procrastination", subtitle: "One small step", icon: AlarmClock, color: "yellow", detail: "Turn an everyday goal into a manageable next step, from finding a file to opening the app you need." },
];

export const Route = createFileRoute("/")({
  head: () => ({
    ...siteSeo("/", homeTitle, homeDescription),
    scripts: [{ type: "application/ld+json", children: safeJson(homeGraph(content)) }],
  }),
  component: Index,
});

function Index() {
  const [detail, setDetail] = useState<number | null>(null);
  return <div className="ollie-page">
    <SiteHeader/>
    <main id="home">
      <section className="hero" aria-labelledby="hero-title">
        <div className="hero-copy">
          <div className="eyebrow"><span/> A little friend. A lot of help.</div>
          <h1 id="hero-title">Your own little<br/>phone <span className="helper">helper.<svg viewBox="0 0 400 24" aria-hidden="true"><path d="M5 16Q192 0 395 13M20 22Q187 9 365 19"/></svg></span></h1>
          <p>Speak naturally. Let Ollie help with everyday phone tasks<br className="desktop-break"/> in your language, powered by Sarvam AI.</p>
          <div className="hero-actions"><DownloadLink/><a className="demo-link" href="#try-ollie">Try the demo <ArrowDown size={17}/></a></div>
          <InstallGuide/>
        </div>
        <CloudDecoration/>
        <div className="landscape"><img src="/assets/ollie-meadow-banner.webp" width={2160} height={720} alt="Ollie friends in a flower-filled meadow" fetchPriority="high"/></div>
      </section>
      <section className="how-section content-width" id="how-it-works">
        <h2>How it works</h2><p className="section-note">A little help in three simple steps.</p>
        <div className="how-grid">
          {[["Speak", "Tap Ollie and say what you need in your own language.", Mic],
            ["Understand", "Ollie detects your language and looks at the context you share.", MessageCircle],
            ["Get help", "Follow the next step or review a confirmation when needed.", Sparkles]].map(([title, description, Icon], index) => {
              const StepIcon = Icon as typeof Mic;
              return <div className="how-card" key={String(title)}><span className="step-icon"><StepIcon size={23}/></span><div><h3>{index + 1}. {String(title)}</h3><p>{String(description)}</p></div></div>;
            })}
        </div>
      </section>
      <section className="feature-section content-width" id="features" aria-labelledby="features-title">
        <h2 id="features-title">Leave it with Ollie</h2><p className="section-note">Ask in Hindi, Tamil, Telugu, Marathi, Bengali, Gujarati, Kannada, Malayalam or English, including mixed speech.</p>
        <div className="feature-grid">{features.map((feature, index) => <button key={feature.title} className={"feature-card " + feature.color} onClick={() => setDetail(index)}>
          <h3>{feature.title}</h3><span className="feature-subtitle">{feature.subtitle}</span>
          <div className="feature-art" aria-hidden="true"><feature.icon size={65} strokeWidth={1.35}/></div>
          <span className="feature-explore" aria-hidden="true">Explore <ArrowRight size={13}/></span>
        </button>)}</div>
      </section>
      <PhoneDemo/>
      <section className="safety-section content-width" id="safety">
        <div className="safety-card"><ShieldCheck size={43} strokeWidth={1.5} aria-hidden="true"/><div><h2>You stay in control</h2>
          <p>Ollie asks before sensitive actions. Review the details of a message or payment yourself, and stop a task whenever you need to.</p>
          <a className="text-link" href="/accessibility-disclosure">Read the accessibility disclosure <ArrowRight size={15}/></a>
        </div></div>
      </section>
      <section className="faq-section content-width" id="faq"><h2>A little more about Ollie</h2>
        {faqs.map(([question, answer]) => <details key={question}><summary>{question}<span aria-hidden="true">+</span></summary><p>{answer}</p></details>)}
      </section>
    </main>
    <SiteFooter/>
    <Dialog open={detail !== null} onOpenChange={(open) => { if (!open) setDetail(null); }}>
      <DialogContent className="ollie-dialog"><img className="dialog-mascot" src={plushUrl} alt=""/>
        <DialogTitle>{detail !== null ? features[detail]?.title : "Meet Ollie"}</DialogTitle>
        <DialogDescription>{detail !== null ? features[detail]?.detail : ""}</DialogDescription>
        <a className="pill-button" href="#try-ollie" onClick={() => setDetail(null)}>Try the demo <ArrowRight size={17}/></a>
      </DialogContent>
    </Dialog>
  </div>;
}

function CloudDecoration() {
  return <div className="hero-clouds" aria-hidden="true">
    {(["left", "right"] as const).map((side) => <svg key={side} className={"cloud hero-cloud hero-cloud-" + side} viewBox="0 0 130 65">
      <g transform={side === "left" ? "translate(130 0) scale(-1 1)" : undefined}>
        <path d="M8 50C0 36 16 26 28 30C25 9 49 4 61 20C74-3 105 5 105 31C124 23 136 48 119 52Z"/>
        <path d="M20 54h87M34 60h49"/>
      </g>
    </svg>)}
  </div>;
}
