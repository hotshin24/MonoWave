"use client";

import Link from "next/link";
import { useShell } from "./ShellProvider";
import { useSession, useWasSignedIn } from "./session";
import { useBagCount } from "./bag";
import { useSignOut } from "./useSignOut";
import styles from "./SiteHeader.module.css";

export function MenuToggle() {
  const { menuOpen, setMenuOpen } = useShell();
  return (
    <button
      type="button"
      className={styles.menuToggle}
      aria-expanded={menuOpen}
      aria-controls="primary-nav"
      onClick={() => setMenuOpen(!menuOpen)}
    >
      <span className={styles.srOnly}>
        {menuOpen ? "Close menu" : "Open menu"}
      </span>
      <span aria-hidden="true" className={styles.burger} />
    </button>
  );
}

export function BagButton() {
  const { setBagOpen } = useShell();
  const count = useBagCount();
  return (
    <button
      type="button"
      className={styles.utilityButton}
      aria-haspopup="dialog"
      onClick={() => setBagOpen(true)}
    >
      Bag ({count})
    </button>
  );
}

/** 로그인했으면 Account · Sign out, 아니면 Sign in. 확인 전에는 자리만 둔다: 지난번에 로그인했으면 두 개, 아니면 하나의 너비라 확인이 끝나도 옆의 링크가 밀리지 않는다 */
export function AccountLink() {
  const { status } = useSession();
  const wasIn = useWasSignedIn();
  if (status === "signedIn")
    return (
      <>
        <Link href="/account">Account</Link>
        <SignOutButton />
      </>
    );
  if (status === "signedOut") return <SignInLink />;
  return (wasIn ? ["Account", "Sign out"] : ["Sign in"]).map((t) => (
    <span key={t} className={styles.accountPending} aria-hidden="true">
      {t}
    </span>
  ));
}

/** Sign in: 팝업을 연다. 주소는 /login이라 새 탭으로 열면 쪽으로 보인다 */
function SignInLink() {
  const { openAuth } = useShell();
  return (
    // eslint-disable-next-line @next/next/no-html-link-for-pages -- 누르면 팝업이 열리고 옮겨 가지 않는다. 주소는 새 탭으로 열 때만 쓴다
    <a
      href="/login"
      onClick={(e) => {
        if (e.metaKey || e.ctrlKey || e.shiftKey) return;
        e.preventDefault();
        openAuth("login");
      }}
    >
      Sign in
    </a>
  );
}

/** 로그아웃 (흐름은 useSignOut) */
function SignOutButton() {
  const signOut = useSignOut();
  return (
    <button type="button" className={styles.utilityButton} onClick={signOut}>
      Sign out
    </button>
  );
}
