import { defineConfig, devices } from "@playwright/test";
if (process.env.C34_057_COPY !== "shop_try" || process.env.PREP_ISOLATED_DB !== "YES" || process.env.PREP_EXTERNAL_BLOCKED !== "YES" || process.env.PREP_FAKE_PAYMENT !== "YES")
  throw new Error("환경: shop_try 격리·외부차단·FAKE 관측 후 확인 필요");
process.env.E2E_BACKEND_PORT = "8402";
process.env.E2E_CUSTOMER_PORT = "3402";
process.env.E2E_ADMIN_PORT = "5402";
process.env.C34_ADMIN_URL = "http://127.0.0.1:5402";
// 기존 앱만 사용: webServer/globalSetup/정책·역할 준비/로그인 파일/비밀 trace 없음.
export default defineConfig({
  testDir: "tests/admin", testMatch: ["fabric-current-live.spec.ts", "closing-live.spec.ts", "deposit-payouts-live.spec.ts"],
  grep: /F088|F069|F080 전용 월|F099 다른 작성자|F099 회계/,
  workers: 1, fullyParallel: false, retries: 0, timeout: 90000,
  reporter: [["list"]], outputDir: process.env.C34_OUTPUT_DIR ?? "/tmp/c34-057-results",
  use: { ...devices["Desktop Chrome"], baseURL: "http://127.0.0.1:5402", trace: "off", screenshot: "off", video: "off", locale: "ko-KR", timezoneId: "Asia/Seoul" },
  projects: [{ name: "c34-copy-chromium" }],
});
