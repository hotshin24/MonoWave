import { defineConfig } from '@playwright/test';

 
const site = process.env.TOSS_TEST_SITE;
if (process.env.TOSS_TEST_RUN !== 'C34-027' || !site) throw new Error('별도 사이트와 실행 명시가 필요합니다');
const url = new URL(site);
if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash)
  throw new Error('인증 정보와 쿼리 없는 사이트 주소만 허용합니다');

export default defineConfig({
  testDir: '.', testMatch: 'window.spec.ts', workers: 1, retries: 0,
  timeout: 30 * 60_000, reporter: 'list',
  outputDir: process.env.TOSS_TEST_OUTPUT ?? '/tmp/C34-027-results',
  use: { baseURL: url.origin, headless: false, trace: 'off', screenshot: 'off', video: 'off' },
  projects: [{ name: 'pc', use: { browserName: 'chromium', viewport: { width: 1440, height: 900 } } },
    { name: 'mobile', use: { browserName: 'chromium', viewport: { width: 390, height: 844 }, isMobile: true } }],
});
