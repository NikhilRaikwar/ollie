import { ArrowRight } from "lucide-react";

export const plushUrl = "/assets/ollie-plush.png";
export const releaseUrl = "https://github.com/NikhilRaikwar/ollie/releases/latest";
export const policies = [
  ["/privacy", "Privacy policy"],
  ["/terms", "Terms"],
  ["/data-policy", "Data policy"],
  ["/accessibility-disclosure", "Accessibility disclosure"],
] as const;

export function DownloadLink({ compact = false }: { compact?: boolean }) {
  return <a className={compact ? "nav-download" : "pill-button"} href={releaseUrl} target="_blank" rel="noreferrer">
    Download APK <ArrowRight size={compact ? 16 : 19} aria-hidden="true"/>
  </a>;
}

export function SiteHeader() {
  return <header className="site-header">
    <a className="brand" href="/#home" aria-label="Ollie home"><img src={plushUrl} width={816} height={892} alt=""/>Ollie</a>
    <nav aria-label="Main navigation">
      <a href="/#how-it-works">How it works</a>
      <a href="/#features">Features</a>
      <a href="/#safety">Safety</a>
      <a href="/#faq">FAQ</a>
    </nav>
    <DownloadLink compact/>
  </header>;
}

export function InstallGuide() {
  return <details className="install-guide">
    <summary>How to install APK on Android <span aria-hidden="true">⌄</span></summary>
    <ol>
      <li>Download <strong>ollie.apk</strong> from the latest release and open it.</li>
      <li>If prompted, turn on <strong>Allow from this source</strong> for your browser or file manager.</li>
      <li>If Play Protect shows a warning, review it. To proceed, tap <strong>More details → Install anyway</strong> if available.</li>
      <li>For restricted Accessibility settings on Android 13+, open <strong>App info → ⋮ → Allow restricted settings</strong> if needed.</li>
    </ol>
  </details>;
}

export function SiteFooter() {
  return <footer className="site-footer">
    <a className="footer-brand" href="/#home"><img src={plushUrl} width={816} height={892} alt=""/>Ollie</a>
    <p>Built with Sarvam AI <span>·</span> MIT License</p>
    <nav className="policy-links" aria-label="Policies">
      {policies.map(([href, label]) => <a key={href} href={href}>{label}</a>)}
      <a href="https://github.com/NikhilRaikwar/ollie" target="_blank" rel="noreferrer">GitHub</a>
    </nav>
    <span className="footer-love">A little less to do. A little more you.</span>
  </footer>;
}
