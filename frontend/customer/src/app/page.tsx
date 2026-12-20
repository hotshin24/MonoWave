import Image from "next/image";
import Link from "next/link";
import { Fragment, Suspense } from "react";
import { hero, sections } from "@/config/home";
import { mediaSrc } from "@/config/site";
import { EditorialBanner, GenderCollections, NewInRail, RailSkeleton, ShopByCategory } from "@/components/home/HomeSections";
import styles from "./page.module.css";

// 고객 메인 : 시안 index.html 흐름. 정적 문구·이미지는 config/home.ts, 상품은 목록 API 성별 조건 (그 성별만).
// 헤더는 메인에서만 히어로 위에 겹친다 (layout/HeaderFrame.tsx).
export default function Home() {
  return (
    <>
      <section className={styles.hero} aria-labelledby="hero-title">
        <Image src={mediaSrc(hero.image)!} alt={hero.alt} fill priority sizes="100vw" unoptimized className={styles.heroImage} />
        <h1 id="hero-title" className={styles.heroTitle}>
          {hero.title}
        </h1>
        <p className={styles.heroText}>{hero.text}</p>
        <Link className={styles.heroBtn} href={hero.cta.href}>
          {hero.cta.label}
        </Link>
      </section>
      {sections.map((s, i) => (
        <Fragment key={i}>
          {s.kind === "rail" ? (
            <Suspense fallback={<RailSkeleton />}>
              <NewInRail rail={s} />
            </Suspense>
          ) : (
            <EditorialBanner banner={s} />
          )}
        </Fragment>
      ))}
      <Suspense fallback={null}>
        <ShopByCategory />
      </Suspense>
      <GenderCollections />
    </>
  );
}
