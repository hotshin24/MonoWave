"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import form from "@/components/ui/Form.module.css";
import styles from "./ChatWidget.module.css";

const HELLO = "Hello! Welcome to MONOWAVE. Ask us about products, orders or returns.";
const SOON = "Thank you for your message. Live chat is opening soon.";





export function ChatWidget() {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [lines, setLines] = useState<{ mine: boolean; text: string }[]>([{ mine: false, text: HELLO }]);
  const button = useRef<HTMLButtonElement>(null);
  const input = useRef<HTMLInputElement>(null);
  const log = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (open) input.current?.focus();
  }, [open]);
  useEffect(() => {
    if (log.current) log.current.scrollTop = log.current.scrollHeight;
  }, [lines]);

  function close() {
    setOpen(false);
    button.current?.focus();
  }
  function send(e: FormEvent) {
    e.preventDefault();
    const said = text.trim();
    if (!said) return;
    setLines((l) => [...l, { mine: true, text: said }, { mine: false, text: SOON }]);
    setText("");
  }

  return (
    <aside className={styles.chat} aria-label="Chat" onKeyDown={(e) => open && e.key === "Escape" && close()}>
      {open && (
        <section id="chat-panel" className={styles.panel} role="dialog" aria-label="Chat with us">
          <header className={styles.head}>
            <div>
              <h2>MONOWAVE</h2>
              <p>How can we help you?</p>
            </div>
            <button type="button" className={styles.close} aria-label="Close chat" onClick={close}>
              ×
            </button>
          </header>
          <div ref={log} className={styles.log} role="log" aria-label="Messages" tabIndex={0}>
            {lines.map((l, i) => (
              <p key={i} className={l.mine ? styles.mine : undefined}>
                {l.text}
              </p>
            ))}
          </div>
          <form className={styles.ask} onSubmit={send}>
            <label>
              <span className={form.srOnly}>Message</span>
              <input ref={input} type="text" maxLength={300} autoComplete="off" placeholder="Type your message" value={text} onChange={(e) => setText(e.target.value)} />
            </label>
            <button type="submit" className={styles.send}>
              Send
            </button>
          </form>
        </section>
      )}
      <button ref={button} type="button" className={styles.button} aria-label={open ? "Close chat window" : "Open chat"} aria-expanded={open} aria-controls="chat-panel" onClick={() => (open ? close() : setOpen(true))}>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true" focusable="false">
          <path d="M4 5h16v11H9l-5 4z M8 9h8 M8 12h5" strokeLinejoin="round" strokeLinecap="round" />
        </svg>
      </button>
    </aside>
  );
}
