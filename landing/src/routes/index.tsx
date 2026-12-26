import { createFileRoute } from "@tanstack/react-router";
import { useEffect, useState, type CSSProperties } from "react";
import { ArrowRight, ArrowDown, ArrowUpRight, Mic, Smartphone, ReceiptText, AlarmClock, MessageCircle, ShieldCheck, Check, Sparkles, Volume2, Pause, Play } from "lucide-react";
import { Dialog, DialogContent, DialogTitle, DialogDescription } from "@/components/ui/dialog";
const mascot = { url: "/assets/ollie-avatar.svg" };
const plush = { url: "/assets/ollie-plush.png" };
const meadow = { url: "/assets/ollie-meadow.png" };
const repositoryUrl = "https://github.com/NikhilRaikwar/ollie";
const releaseUrl = "https://github.com/NikhilRaikwar/ollie/releases/latest";
type PolicyPage = "privacy" | "terms";
const policyCopy: Record<PolicyPage, { title: string; text: string }> = {
  privacy: {
    title: "Privacy policy",
    text: "Ollie records a short voice request only after you tap the floating Ollie bubble. It sends the recording over HTTPS to the Ollie backend for Saaras transcription, planning with Sarvam 105B, and a Bulbul spoken reply. When you ask for help inside another app, Ollie can send a compact snapshot of visible screen controls. Password and OTP fields are redacted when Android exposes those labels. Selected scans are sent to Sarvam Document AI; Sarvam keeps uploaded documents and results for 45 days by default. Ollie has no ads, does not sell personal data, and keeps recent activity titles on your device where you can clear them.",
  },
  terms: {
    title: "Terms and conditions",
    text: "Ollie is open-source software under the MIT License and is provided without warranty. You remain in control: review each screen and confirmation before messages or posts are sent, payments are made, forms are submitted, verification codes are entered, or data is deleted. Ollie is a general helper, not legal, medical, or financial advice. Use it lawfully on devices and accounts you are allowed to access.",
  },
};

export const Route = createFileRoute("/")({
  head: () => ({ meta: [
    { title: "Ollie — Your own little phone helper" },
    { name: "description", content: "Meet Ollie, an open-source, voice-first Android helper for Indian languages. Leave the little things with Ollie." },
    { property: "og:title", content: "Ollie — Your own little phone helper" },
    { property: "og:description", content: "A little blue friend. A little less to do. Meet your voice-first Android helper." },
    { property: "og:type", content: "website" },
    { name: "twitter:card", content: "summary_large_image" },
  ] }),
  component: Index,
});

function Cloud({ className = "" }: { className?: string }) {
  return <svg className={`cloud ${className}`} viewBox="0 0 130 65" fill="none" aria-hidden="true"><path d="M8 50C0 36 16 26 28 30C25 9 49 4 61 20C74-3 105 5 105 31C124 23 136 48 119 52Z"/><path d="M20 54h87M34 60h49"/><path className="cloud-hatch" d="m12 45 8-7m-1 11 9-8m70 7 11-9m-1 10 9-7"/></svg>;
}

function Mascot({ className = "", paused = false }: { className?: string; paused?: boolean }) {
  const [happy, setHappy] = useState(false);
  const [tilt, setTilt] = useState(0);
  return <button className={`mascot ${className} ${happy ? "happy" : ""} ${paused ? "paused" : ""}`} aria-label="Give Ollie a little boop" onClick={() => setHappy(!happy)} onPointerMove={(e) => { const box = e.currentTarget.getBoundingClientRect(); setTilt(((e.clientX - box.left) / box.width - .5) * 18); }} onPointerLeave={() => setTilt(0)} style={{ "--tilt": `${tilt}deg` } as CSSProperties}>
    <span className="mascot-body"><img src={plush.url} width="620" height="690" alt="Ollie, your little blue friend" /><span className="plush-wave" aria-hidden="true"><img src={plush.url} alt=""/></span><span className="mascot-cheek left"/><span className="mascot-cheek right"/></span>
    <span className="boop-message">{happy ? "You're my favourite! ♡" : "psst… boop me!"}</span>
    {happy && <span className="little-heart" aria-hidden="true">♡</span>}
  </button>;
}

const features = [
  { title: <>Voice in any<br/>Indian language</>, color: "blue", icon: "voice", detail: "Speak naturally. Ollie is designed to understand you in your own language." },
  { title: <>Sees your phone<br/>screen</>, color: "pink", icon: "phone", detail: "A helper that understands what's on your screen, so you don't have to explain every little thing." },
  { title: <>Reads bills<br/>& forms</>, color: "lilac", icon: "bill", detail: "Make sense of everyday bills and forms with a little help from Ollie." },
  { title: <>Stops<br/>procrastination</>, color: "yellow", icon: "clock", detail: "Turn your ‘I'll do it later’ into a small, manageable next step." },
  { title: <>Works over<br/>any app</>, color: "green", icon: "chat", detail: "Ollie is designed to help across your Android apps, right where you need it." },
  { title: <>Safe human<br/>confirmation</>, color: "peach", icon: "shield", detail: "You're always in charge. Ollie asks for your confirmation before taking an action." },
];
const languages = ["Hindi", "Hinglish", "Tamil"] as const;
type Language = typeof languages[number];
const demoCopy: Record<Language, { request: string; prompt: string }> = {
  Hindi: { request: "माँ को मैसेज भेज दो", prompt: "माँ को मैसेज भेजूँ?" },
  Hinglish: { request: "Mom ko message bhej do", prompt: "Send message to Mom?" },
  Tamil: { request: "அம்மாவுக்கு செய்தி அனுப்பு", prompt: "அம்மாவுக்கு அனுப்பவா?" },
};

function Index() {
  const [ready, setReady] = useState(false);
  const [paused, setPaused] = useState(false);
  const [language, setLanguage] = useState<Language>("Hinglish");
  const [demoState, setDemoState] = useState("confirm");
  const [demoResult, setDemoResult] = useState("");
  const [detail, setDetail] = useState<number | null>(null);
  const [policy, setPolicy] = useState<PolicyPage | null>(null);
  useEffect(() => { setReady(true); setPaused(window.matchMedia("(prefers-reduced-motion: reduce)").matches); }, []);
  async function confirmDemo() {
    const apiUrl = import.meta.env["VITE_API_URL"]?.replace(/\/$/, "");
    if (!apiUrl) {
      setDemoResult("Demo complete. No real message was sent.");
      setDemoState("sent");
      return;
    }
    try {
      const response = await fetch(`${apiUrl}/api/plan`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          goal: demoCopy[language].request,
          language_code: language === "Hindi" ? "hi-IN" : language === "Tamil" ? "ta-IN" : "hi-IN",
          current_package: "com.example.chat",
          ui_nodes: [{ id: "mom-chat", text: "Mom chat", clickable: true }, { id: "send-button", text: "Send message", clickable: true }],
          step_history: [],
        }),
      });
      if (!response.ok) throw new Error("Planner request failed");
      const payload = await response.json();
      const needsConfirmation = payload.action === "ask_confirmation" || payload.requires_confirmation;
      const spokenReply = payload.spoken_reply || (needsConfirmation ? "Please check before sending. Nothing has been sent." : "This is only a demo. Nothing was sent.");
      const speech = await fetch(`${apiUrl}/api/tts`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          text: spokenReply,
          language_code: language === "Hindi" ? "hi-IN" : language === "Tamil" ? "ta-IN" : "hi-IN",
        }),
      });
      if (!speech.ok) throw new Error("Voice response unavailable");
      const audioUrl = URL.createObjectURL(await speech.blob());
      const player = new Audio(audioUrl);
      player.addEventListener("ended", () => URL.revokeObjectURL(audioUrl), { once: true });
      void player.play().catch(() => undefined);
      setDemoResult(needsConfirmation ? "Ollie asks before sending. No message was sent." : "Demo complete. No real message was sent.");
    } catch {
      setDemoResult("Backend unavailable. This demo did not send a message.");
    }
    setDemoState("sent");
  }
  return <div className={`ollie-page ${paused ? "motion-off" : ""}`}>
    <header className="site-header">
      <a className="brand" href="#home" aria-label="Ollie home"><img src={mascot.url} alt=""/>Ollie</a>
      <nav aria-label="Main navigation"><a href="#how-it-works">How it works</a><a href="#features">Features</a><a href="#try-ollie">Try Ollie</a><a href="#faq">FAQ</a></nav>
      <a className="github-link" href={repositoryUrl} target="_blank" rel="noreferrer">GitHub <ArrowUpRight size={17}/></a>
    </header>
    <main id="home">
      <section className="hero" aria-labelledby="hero-title">
        <div className="hero-copy"><div className="eyebrow"><span/> A little friend. A lot of help.</div><h1 id="hero-title">Your own little<br/>phone <span className="helper">helper.<svg viewBox="0 0 400 24" aria-hidden="true"><path d="M5 16Q192 0 395 13M20 22Q187 9 365 19"/></svg></span></h1>
        <p>Open-source, voice-first Android agent for<br className="desktop-break"/> Indian languages. Powered by Sarvam AI.</p>
        <div className="hero-actions"><a className="pill-button" href={releaseUrl} target="_blank" rel="noreferrer">Download APK <ArrowRight size={19}/></a><a className="demo-link" href="#try-ollie">Try the demo <ArrowDown size={17}/></a></div></div>
        <div className="floating-friend"><Mascot paused={paused}/><svg className="paper-plane" viewBox="0 0 100 80" aria-hidden="true"><path d="M8 35 90 8 57 69 40 47Z"/><path className="plane-coral" d="M8 35 90 8 40 47Z"/><path d="m40 47 50-39-39 48-11-9v17l11-8"/></svg><svg className="flight-path" viewBox="0 0 180 100" aria-hidden="true"><path d="M0 70C75 119 135 19 104 16C58 9 80 116 173 24"/></svg></div>
        <Cloud className="cloud-one"/><Cloud className="cloud-two"/>
        <div className="landscape" id="how-it-works"><img src={meadow.url} alt="Two little blue Ollie friends helping with a phone and a map in a flowery village meadow" fetchPriority="high"/></div>
      </section>
      <section className="feature-section content-width" id="features" aria-labelledby="features-title"><h2 id="features-title">Leave it with Ollie</h2><p className="section-note">The everyday stuff, made a little easier.</p>
        <div className="feature-grid">{features.map((feature, i) => <button key={feature.color} className={`feature-card ${feature.color}`} onClick={() => setDetail(i)}><h3>{feature.title}</h3><div className="feature-art" aria-hidden="true">
          {feature.icon === "voice" && <div className="waveform">{[12,24,36,24,48,64,43,30,54,65,42,25,39,27,20,10].map((h, j) => <span key={j} style={{ height: h, animationDelay: `${j * .08}s` }}/>)}</div>}
          {feature.icon === "phone" && <div className="drawn-phone"><span/><Mic size={46} strokeWidth={2}/></div>}
          {feature.icon === "bill" && <div className="drawn-bill"><ReceiptText size={50} strokeWidth={1.4}/><span>a little<br/>less paperwork</span></div>}
          {feature.icon === "clock" && <AlarmClock className="clock-art" size={94} strokeWidth={1.4}/>}
          {feature.icon === "chat" && <div className="chat-art"><MessageCircle/><MessageCircle/><MessageCircle/></div>}
          {feature.icon === "shield" && <ShieldCheck className="shield-art" size={98} strokeWidth={1.35}/>}
        </div><span className="card-discover">Meet your helper <ArrowUpRight size={14}/></span></button>)}</div>
      </section>
      <section className="demo-section content-width" id="try-ollie" aria-labelledby="demo-title"><h2 id="demo-title">Take Ollie for a spin</h2><p className="section-note">A tiny preview of your new sidekick. No install needed.</p>
        <div className="demo-stage"><Sparkles className="demo-sparkle one" size={29}/><Sparkles className="demo-sparkle two" size={22}/><span className="demo-sticker">you say it.<br/><em>Ollie gets it.</em></span>
          <div className="phone-frame"><div className="phone-camera"/><div className="phone-content"><div className="demo-mascot"><Mascot paused={paused}/></div><div className="confirmation" aria-live="polite">{demoState === "confirm" ? <><p>{demoCopy[language].prompt}</p><div className="confirmation-actions"><button onClick={confirmDemo}><Check size={15}/> Confirm demo</button><button onClick={() => { setDemoState("cancelled"); setDemoResult(""); }}>Cancel</button></div></> : <><p>{demoState === "sent" ? demoResult || "Demo complete. No real message was sent." : "No problem. You're in control."}</p><button className="try-again" onClick={() => { setDemoState("confirm"); setDemoResult(""); }}>Try again <ArrowRight size={14}/></button></>}</div><div className="voice-request"><Mic size={13}/><span>“{demoCopy[language].request}”</span></div></div></div>
          <div className="language-tabs" role="group" aria-label="Demo language">{languages.map((l) => <button key={l} aria-pressed={language === l} onClick={() => { setLanguage(l); setDemoState("confirm"); setDemoResult(""); }}><Volume2 size={17}/>{l}</button>)}</div>
        </div><p className="demo-disclaimer">An interactive illustration — no real messages are sent.</p>
      </section>
      <section className="download-section content-width"><h2>Download Ollie for Android</h2><p>Your phone. Your language. Your little helper.</p><a className="pill-button" href={releaseUrl} target="_blank" rel="noreferrer"><Smartphone size={18}/> Download APK <span>(Free & Open Source)</span><ArrowRight size={18}/></a><p className="install-tip">Open-source APK (not on Play Store yet): tap More details → Install anyway.<br/>On Android 13+, if Accessibility says Restricted Setting, open App Info → ⋮ → Allow restricted settings once.</p><span className="download-note">Made for Android. Made for you.</span></section>
      <section className="faq-section content-width" id="faq"><h2>A little more about Ollie</h2>{[{ q: "What is Ollie?", a: "Ollie is an open-source, voice-first Android helper designed to make everyday tasks easier in Indian languages." }, { q: "Will Ollie act without asking me?", a: "You're in charge. Ollie asks for your confirmation before sending messages, submitting forms, making payments, using a verification code, or deleting something." }, { q: "Where can I get the Android app?", a: "Download the latest APK from Ollie's GitHub Releases page. The APK build is produced by GitHub Actions." }].map((item) => <details key={item.q}><summary>{item.q}<span>+</span></summary><p>{item.a}</p></details>)}</section>
    </main>
    <footer><a className="footer-brand" href="#home"><img src={mascot.url} alt=""/>Ollie</a><p>Built with Sarvam AI <span>·</span> MIT License <span>·</span> <a href={repositoryUrl} target="_blank" rel="noreferrer">GitHub <ArrowUpRight size={13}/></a></p><nav className="policy-links" aria-label="Policies"><button onClick={() => setPolicy("privacy")}>Privacy policy</button><button onClick={() => setPolicy("terms")}>Terms & conditions</button></nav><span className="footer-love">A little less to do. A little more you.</span>{ready && <button className="motion-control" aria-label={paused ? "Play animations" : "Pause animations"} onClick={() => setPaused(!paused)}>{paused ? <Play size={13}/> : <Pause size={13}/>} Motion {paused ? "off" : "on"}</button>}</footer>
    <Dialog open={detail !== null} onOpenChange={(open) => { if (!open) setDetail(null); }}><DialogContent className="ollie-dialog"><img className="dialog-mascot" src={mascot.url} alt="Ollie"/><DialogTitle>{detail !== null ? features[detail]?.title : "Meet Ollie"}</DialogTitle><DialogDescription>{detail !== null ? features[detail]?.detail : ""}</DialogDescription><a className="pill-button" href="#try-ollie" onClick={() => setDetail(null)}>Try the demo <ArrowRight size={17}/></a></DialogContent></Dialog>
    <Dialog open={policy !== null} onOpenChange={(open) => { if (!open) setPolicy(null); }}><DialogContent className="ollie-dialog policy-dialog"><DialogTitle>{policy ? policyCopy[policy].title : "Ollie policies"}</DialogTitle><DialogDescription>{policy ? policyCopy[policy].text : ""}</DialogDescription><a href={repositoryUrl} target="_blank" rel="noreferrer">Read the full open-source project <ArrowUpRight size={14}/></a></DialogContent></Dialog>
  </div>;
}
