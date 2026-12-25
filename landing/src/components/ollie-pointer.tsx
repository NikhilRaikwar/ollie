import { useEffect, useRef, useState } from "react";
const mascot = { url: "/assets/ollie-avatar.svg" };

/** Decorative mouse replacement: never intercepts a visitor's clicks. */
export function OlliePointer() {
  const pointer = useRef<HTMLDivElement>(null);
  const [loaded, setLoaded] = useState(false);

  useEffect(() => {
    const image = pointer.current?.querySelector("img");
    if (image?.complete && image.naturalWidth > 0) setLoaded(true);
  }, []);

  useEffect(() => {
    const element = pointer.current;
    if (!loaded || !element) return;
    const mouseAvailable = window.matchMedia("(any-hover: hover) and (any-pointer: fine)");
    element.dataset["ready"] = "true";
    let lastX = 0;
    let active = false;
    const hide = () => {
      active = false;
      element.dataset["visible"] = "false";
      document.documentElement.classList.remove("ollie-pointer-active");
    };
    const move = (event: PointerEvent) => {
      if (event.pointerType !== "mouse" || !mouseAvailable.matches) { hide(); return; }
      const lean = active ? Math.max(-18, Math.min(18, (event.clientX - lastX) * 1.2)) : 0;
      lastX = event.clientX;
      active = true;
      element.style.transform = `translate3d(${event.clientX}px, ${event.clientY}px, 0)`;
      element.style.setProperty("--pointer-lean", `${lean}deg`);
      element.dataset["visible"] = "true";
      element.dataset["interactive"] = String(event.target instanceof Element && !!event.target.closest("a, button, summary, input, select, textarea, [role='button']"));
      document.documentElement.classList.add("ollie-pointer-active");
    };
    const press = () => { element.dataset["pressed"] = "true"; };
    const release = () => { element.dataset["pressed"] = "false"; };
    const leave = (event: PointerEvent) => { if (!event.relatedTarget) hide(); };
    const keyboard = (event: KeyboardEvent) => { if (event.key === "Tab") hide(); };
    window.addEventListener("pointermove", move, { passive: true });
    window.addEventListener("pointerdown", press, { passive: true });
    window.addEventListener("pointerup", release, { passive: true });
    window.addEventListener("pointercancel", hide);
    window.addEventListener("blur", hide);
    document.addEventListener("pointerout", leave);
    window.addEventListener("keydown", keyboard);
    mouseAvailable.addEventListener("change", hide);
    return () => {
      hide();
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerdown", press);
      window.removeEventListener("pointerup", release);
      window.removeEventListener("pointercancel", hide);
      window.removeEventListener("blur", hide);
      document.removeEventListener("pointerout", leave);
      window.removeEventListener("keydown", keyboard);
      mouseAvailable.removeEventListener("change", hide);
    };
  }, [loaded]);

  return <div ref={pointer} className="ollie-pointer" data-testid="ollie-pointer" data-visible="false" aria-hidden="true">
    <span className="ollie-pointer-plush"><img src={mascot.url} alt="" draggable={false} onLoad={() => setLoaded(true)} onError={() => setLoaded(false)}/><span className="ollie-pointer-sparkle">✦</span></span>
  </div>;
}
