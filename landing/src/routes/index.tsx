import { createFileRoute } from "@tanstack/react-router";
import { useState, type CSSProperties } from "react";
import { ArrowRight, ArrowDown, Mic, Smartphone, ScanLine, AlarmClock, ShieldCheck, Compass, Check, Sparkles, Volume2, FileSearch, Play, RotateCcw, MessageCircle } from "lucide-react";
import { Dialog, DialogContent, DialogTitle, DialogDescription } from "@/components/ui/dialog";
import { DownloadLink, InstallGuide, SiteFooter, SiteHeader, plushUrl } from "@/components/site-chrome";
import { demoFlows, demoLanguages, examples, type DemoFlow, type DemoLanguage } from "@/lib/demo-examples";
import content from "../../content/site-content.json";
import { homeGraph, homeTitle, homeDescription, safeJson } from "@/lib/seo-data.mjs";
import { siteSeo } from "@/lib/site-seo";

const { faqs, installSteps } = content;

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

function Mascot() {
  const [happy, setHappy] = useState(false);
  const [tilt, setTilt] = useState(0);
  return <button className={"mascot " + (happy ? "happy" : "")} aria-label="Boop Ollie" onClick={() => setHappy(!happy)}
    onPointerMove={(e) => { const box = e.currentTarget.getBoundingClientRect(); setTilt(((e.clientX - box.left) / box.width - .5) * 14); }}
    onPointerLeave={() => setTilt(0)} style={{ "--tilt": tilt + "deg" } as CSSProperties}>
    <span className="mascot-body"><img src={plushUrl} width={816} height={892} alt="Ollie, a fuzzy sky-blue plush friend"/></span>
    <span className="boop-message">{happy ? "Hello, friend! ♡" : "Boop me!"}</span>
  </button>;
}

function PhoneDemo() {
  const [language, setLanguage] = useState<DemoLanguage>("Hinglish");
  const [flow, setFlow] = useState<DemoFlow>("Find a file");
  const [step, setStep] = useState(-1);
  const [choice, setChoice] = useState<"approved" | "cancelled" | null>(null);
  const example = examples[flow][language];
  const reset = () => { setStep(-1); setChoice(null); };
  const complete = step >= example.steps.length;
  return <section className="demo-section content-width" id="try-ollie" aria-labelledby="demo-title">
    <h2 id="demo-title">Take Ollie for a spin</h2>
    <p className="section-note">Pick a language and a task to see how a request could unfold.</p>
    <div className="demo-stage">
      <div className="demo-controls">
        <div className="control-label">1 · Choose a language</div>
        <div className="demo-options" role="group" aria-label="Demo language">{demoLanguages.map((item) =>
          <button key={item} aria-pressed={language === item} onClick={() => { setLanguage(item); reset(); }}><Volume2 size={15}/>{item}</button>)}</div>
        <div className="control-label">2 · Choose a task</div>
        <div className="demo-options flow-options" role="group" aria-label="Demo task">{demoFlows.map((item) =>
          <button key={item} aria-pressed={flow === item} onClick={() => { setFlow(item); reset(); }}>{item}</button>)}</div>
        <p className="demo-hint">This is an interactive preview. It does not access your phone or perform actions.</p>
      </div>
      <div className="phone-frame" aria-label="Ollie phone preview">
        <div className="phone-camera"/>
        <div className="phone-content">
          <div className="demo-mascot"><img src={plushUrl} alt=""/></div>
          <div className="voice-request"><Mic size={15}/><span lang={language === "Tamil" ? "ta" : language === "Marathi" ? "mr" : language === "Hindi" ? "hi" : undefined}>{example.request}</span></div>
          <div className="confirmation" aria-live="polite">
            {step < 0 ? <><p>Ready to preview?</p><button className="demo-primary" onClick={() => setStep(0)}><Play size={14}/> Start preview</button></> :
              choice ? <><p>{choice === "approved" ? "Confirmed in the demo. No payment was made." : "Cancelled. No payment was made."}</p><button className="demo-primary" onClick={reset}><RotateCcw size={14}/> Replay</button></> :
              complete ? <><p>Preview complete.</p><button className="demo-primary" onClick={reset}><RotateCcw size={14}/> Replay</button></> :
              <><p>{example.steps[step]}</p>
                {example.confirmation && step === example.steps.length - 1 ?
                  <><p className="confirm-question">{example.confirmation}</p><div className="confirmation-actions"><button onClick={() => setChoice("approved")}><Check size={14}/> Confirm</button><button onClick={() => setChoice("cancelled")}>Cancel</button></div></> :
                  <button className="demo-primary" onClick={() => setStep(step + 1)}>Next step <ArrowRight size={14}/></button>}
              </>}
          </div>
        </div>
      </div>
    </div>
  </section>;
}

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
        <div className="hero-mascot"><Mascot/></div>
        <CloudDecoration/>
        <div className="landscape"><img src="/assets/ollie-meadow.png" width={2160} height={720} alt="Ollie friends in a flower-filled meadow" fetchPriority="high"/></div>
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
        </button>)}</div>
      </section>
      <PhoneDemo/>
      <section className="safety-section content-width" id="safety">
        <div className="safety-card"><ShieldCheck size={43} strokeWidth={1.5}/><div><h2>You stay in control</h2>
          <p>Ollie asks before sensitive actions. Review the details of a message or payment yourself, and stop a task whenever you need to.</p>
          <a className="text-link" href="/accessibility-disclosure">Read the accessibility disclosure <ArrowRight size={15}/></a>
        </div></div>
      </section>
      <section className="download-section content-width" id="install"><h2>Download Ollie for Android</h2><p>Your phone. Your language. Your little helper.</p><DownloadLink/><InstallGuide/>
        <h3>Install and start in 3 steps</h3>
        <ol className="install-steps">{installSteps.map((step) => <li key={step.name}><strong>{step.name}</strong><p>{step.text}</p></li>)}</ol>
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
  return <svg className="cloud cloud-one" viewBox="0 0 130 65" fill="none" aria-hidden="true">
    <path d="M8 50C0 36 16 26 28 30C25 9 49 4 61 20C74-3 105 5 105 31C124 23 136 48 119 52Z"/>
    <path d="M20 54h87M34 60h49"/>
  </svg>;
}
