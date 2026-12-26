import { useEffect, useState, type ReactNode, type CSSProperties } from "react";
import {
  ArrowLeft, BatteryFull, Check, ChevronRight, FileText, Folder, Image, Mic,
  MoreVertical, Play, RotateCcw, Search, ShieldAlert, Signal, Smartphone,
  Volume2, Wifi, Youtube, Zap,
} from "lucide-react";
import { demoFlows, demoLanguages, type DemoFlow, type DemoLanguage } from "@/lib/demo-examples";
import { requestFor, simulationCopy, simulationLabels } from "@/lib/simulation-copy";

type Phase = "home" | "listen" | "launch" | "search" | "result" | "document" | "playing" | "scan" | "summary" | "payment" | "shield" | "cancelled" | "continued";
type Choice = "cancelled" | "continued" | null;

const timelines: Record<DemoFlow, readonly Phase[]> = {
  "Find a file": ["listen", "launch", "search", "result", "document"],
  "Search YouTube": ["listen", "launch", "search", "result", "playing"],
  "Scan & Explain": ["listen", "scan", "summary"],
  "Confirm a payment": ["listen", "payment", "shield"],
};
const duration: Partial<Record<Phase, number>> = { listen: 1600, launch: 1000, search: 2500, result: 1500, scan: 4800, payment: 1400 };

function useReducedMotion() {
  const [reduced, setReduced] = useState(false);
  useEffect(() => {
    const query = window.matchMedia("(prefers-reduced-motion: reduce)");
    const update = () => setReduced(query.matches);
    update();
    query.addEventListener("change", update);
    return () => query.removeEventListener("change", update);
  }, []);
  return reduced;
}

function AppIcon({ name }: { name: "Files" | "YouTube" | "Photos" | "Phone" }) {
  const Icon = name === "Files" ? Folder : name === "YouTube" ? Youtube : name === "Photos" ? Image : Smartphone;
  return <span className={"sim-app-icon sim-icon-" + name.toLowerCase()}><Icon size={22} strokeWidth={2}/></span>;
}

function Ripple({ children, active = false }: { children: ReactNode; active?: boolean }) {
  return <div className={"sim-ripple-target" + (active ? " is-targeted" : "")}>{children}{active && <i className="sim-ripple" aria-hidden="true"/>}</div>;
}

function HomeScreen({ target }: { target: "Files" | "YouTube" | undefined }) {
  return <div className="sim-home">
    <div className="sim-home-clock">10:24</div><div className="sim-home-date">Tuesday, 18 June</div>
    <div className="sim-home-apps">{(["Files", "YouTube", "Photos", "Phone"] as const).map((name) =>
      <div className="sim-home-app" key={name}>
        <Ripple active={target === name}><AppIcon name={name}/></Ripple><span>{name}</span>
      </div>)}</div>
  </div>;
}

function SearchBar({ query, typing }: { query: string; typing: boolean }) {
  return <Ripple active={typing}><div className="sim-search"><Search size={14}/><span className={typing ? "sim-type" : ""} style={{ "--chars": query.length } as CSSProperties}>{query}</span></div></Ripple>;
}

function FilesScreen({ phase }: { phase: Phase }) {
  return <div className="sim-app-screen" key="files">
    <div className="sim-app-heading"><Folder size={18}/> Files <MoreVertical size={15}/></div>
    <SearchBar query="Aadhaar" typing={phase === "search"}/>
    <div className="sim-app-label">{phase === "search" ? "Searching files" : "Search results"}</div>
    {phase === "result" && <Ripple active><div className="sim-file-row"><span className="sim-pdf"><FileText size={19}/></span><span><b>Aadhaar_Card.pdf</b><small>PDF document · Downloads</small></span></div></Ripple>}
    {phase === "search" && <div className="sim-search-skeleton"><i/><i/></div>}
  </div>;
}

function DocumentScreen() {
  return <div className="sim-app-screen">
    <div className="sim-app-heading"><ArrowLeft size={17}/> Document preview</div>
    <div className="sim-document">
      <FileText size={26}/><b>Aadhaar_Card.pdf</b>
      <div className="sim-document-lines"><i/><i/><i/></div>
      <small>Sample document · No personal data</small>
    </div>
  </div>;
}

function EpisodeArt() {
  return <div className="sim-episode-art" aria-hidden="true">
    <span className="sim-art-sun"/><span className="sim-art-building one"/><span className="sim-art-building two"/>
    <span className="sim-art-person one"/><span className="sim-art-person two"/>
    <span className="sim-art-play"><Play size={13} fill="currentColor"/></span>
  </div>;
}

function YoutubeScreen({ phase }: { phase: Phase }) {
  return <div className="sim-app-screen">
    <div className="sim-app-heading sim-youtube-heading"><Youtube size={21} fill="#ef4444" color="#ef4444"/> YouTube <MoreVertical size={15}/></div>
    {phase === "playing" ? <>
      <EpisodeArt/><div className="sim-video-progress"><i/></div>
      <div className="sim-video-title">Taarak Mehta · Episode preview</div>
      <div className="sim-sound-bars" aria-label="Playing">{[1, 2, 3, 4, 5].map(n => <i key={n} style={{ "--bar": n } as CSSProperties}/>)}</div>
    </> : <>
      <SearchBar query="Taarak Mehta" typing={phase === "search"}/>
      <div className="sim-app-label">{phase === "search" ? "Searching YouTube" : "Search results"}</div>
      {phase === "result" && <Ripple active><EpisodeArt/><div className="sim-video-title">Taarak Mehta · Episode preview</div><small>Episode · Video</small></Ripple>}
    </>}
  </div>;
}

function BillScreen({ phase, language }: { phase: Phase; language: DemoLanguage }) {
  const labels = simulationLabels[language];
  return <div className="sim-app-screen">
    <div className="sim-app-heading"><Zap size={17}/> Scan & Explain</div>
    {phase === "scan" ? <div className="sim-bill">
      <div className="sim-bill-head"><Zap size={18}/> Electricity bill</div>
      <div className="sim-document-lines"><i/><i/><i/></div>
      <p>Amount due <b>₹1,240</b></p><p>Due date <b>18 June</b></p>
      <span className="sim-scan-beam"/>
    </div> : <div className="sim-summary">
      <b>{labels.summary}</b><p><span>{labels.amount}</span><strong>₹1,240</strong></p>
      <p><span>{labels.date}</span><strong>{labels.dateValue}</strong></p><p><span>{labels.status}</span><strong>{labels.due}</strong></p>
    </div>}
  </div>;
}

function PaymentScreen({ phase, language, onChoice }: { phase: Phase; language: DemoLanguage; onChoice: (choice: Choice) => void }) {
  const copy = simulationCopy[language];
  const labels = simulationLabels[language];
  return <div className="sim-app-screen sim-payment">
    <div className="sim-app-heading"><ArrowLeft size={17}/> UPI payment</div>
    <div className="sim-pay-details"><span className="sim-pay-avatar">?</span><b>Unknown recipient</b><strong>₹4,999</strong></div>
    <div className="sim-pay-button">Pay ₹4,999</div>
    {phase === "shield" && <div className="sim-sheet">
      <div className="sim-sheet-handle"/><b><ShieldAlert size={16}/> {labels.payment}</b>
      <p lang={language === "Hindi" ? "hi" : language === "Tamil" ? "ta" : language === "Marathi" ? "mr" : "en"}>{copy.shield}</p>
      <div className="sim-sheet-actions"><button aria-label="Cancel" onClick={() => onChoice("cancelled")}>{labels.cancel}</button><button aria-label="Continue" onClick={() => onChoice("continued")}>{labels.continue}</button></div>
    </div>}
  </div>;
}

function PhoneScreen({ phase, flow, language, onChoice }: { phase: Phase; flow: DemoFlow; language: DemoLanguage; onChoice: (choice: Choice) => void }) {
  const copy = simulationCopy[language];
  const isHome = ["home", "listen", "launch", "cancelled", "continued"].includes(phase);
  const speech = phase === "listen" ? requestFor(flow, language)
    : phase === "document" ? copy.found : phase === "playing" ? copy.playing
    : phase === "summary" ? copy.summary : phase === "cancelled" ? copy.cancelled
    : phase === "continued" ? copy.continued : null;
  const mascotState = phase === "listen" ? "listening" : phase === "shield" ? "shield"
    : speech ? "speaking" : phase === "home" ? "idle" : "thinking";
  return <div className={"sim-phone sim-phase-" + phase}>
    <div className="sim-screen">
      <div className="sim-status"><span>10:24</span><span><Signal size={12}/><Wifi size={12}/><BatteryFull size={15}/> 86%</span></div>
      <div className="sim-viewport">
        {isHome ? <HomeScreen target={phase === "launch" ? flow === "Find a file" ? "Files" : "YouTube" : undefined}/>
          : (flow === "Find a file" && (phase === "search" || phase === "result")) ? <FilesScreen phase={phase}/>
          : phase === "document" ? <DocumentScreen/>
          : flow === "Search YouTube" ? <YoutubeScreen phase={phase}/>
          : phase === "scan" || phase === "summary" ? <BillScreen phase={phase} language={language}/>
          : <PaymentScreen phase={phase} language={language} onChoice={onChoice}/>}
        <div className={"sim-ollie sim-ollie-" + mascotState} aria-hidden="true">
          <span className="sim-ollie-halo"/><img src="/ollie-plushie.png" width={816} height={892} alt=""/>
          {mascotState === "listening" && <span className="sim-listen-waves"><i/><i/><i/></span>}
        </div>
        {speech && <div className="sim-speech" role="status">{speech}</div>}
      </div>
      <div className="sim-gesture"><i/></div>
    </div>
  </div>;
}

export function PhoneDemo() {
  const [language, setLanguage] = useState<DemoLanguage>("Hinglish");
  const [flow, setFlow] = useState<DemoFlow>("Find a file");
  const [step, setStep] = useState(-1);
  const [choice, setChoice] = useState<Choice>(null);
  const [run, setRun] = useState(0);
  const reduced = useReducedMotion();
  const timeline = timelines[flow];
  const phase: Phase = choice ?? (step < 0 ? "home" : timeline[step] ?? "home");
  const finished = !!choice || (step >= 0 && step === timeline.length - 1 && phase !== "shield");
  useEffect(() => {
    const ms = duration[phase];
    if (step < 0 || !ms || choice || step >= timeline.length - 1) return;
    const timer = window.setTimeout(() => setStep(s => s + 1), reduced ? Math.min(ms, 650) : ms);
    return () => window.clearTimeout(timer);
  }, [phase, step, choice, timeline, reduced, run]);
  const reset = () => { setStep(-1); setChoice(null); };
  const indicator = finished ? 3 : step < 0 || phase === "listen" ? 1 : 2;
  return <section className="demo-section content-width" id="try-ollie" aria-labelledby="demo-title">
    <h2 id="demo-title">Take Ollie for a spin</h2>
    <p className="section-note">Pick a language and a task, then watch Ollie help on a sample phone.</p>
    <div className="simulation-stage">
      <div className="simulation-controls">
        <div className="control-label">1 · Choose a language</div>
        <div className="demo-options" role="group" aria-label="Demo language">{demoLanguages.map(item =>
          <button key={item} aria-pressed={language === item} onClick={() => { reset(); setLanguage(item); }}><Volume2 size={15}/>{item}</button>)}</div>
        <div className="control-label">2 · Choose a task</div>
        <div className="demo-options flow-options" role="group" aria-label="Demo task">{demoFlows.map(item =>
          <button key={item} aria-pressed={flow === item} onClick={() => { reset(); setFlow(item); }}>{item}</button>)}</div>
        <div className="sim-progress" aria-label={`Stage ${indicator} of 3`}>
          {["Listening", "Navigating", "Done"].map((label, i) => <span className={i + 1 <= indicator && step >= 0 ? "reached" : ""} key={label}>
            {i + 1}. {label}{i < 2 && <ChevronRight size={12}/>}
          </span>)}
        </div>
        <button className="sim-start" onClick={() => { setChoice(null); setStep(0); setRun(r => r + 1); }}>
          {step < 0 ? <Play size={16}/> : <RotateCcw size={16}/>} {step < 0 ? "Start preview" : finished ? "Replay" : "Restart preview"}
        </button>
      </div>
      <PhoneScreen key={run} phase={phase} flow={flow} language={language} onChoice={setChoice}/>
    </div>
    <p className="simulation-note">Interactive on-page preview — does not access your real phone.</p>
  </section>;
}
