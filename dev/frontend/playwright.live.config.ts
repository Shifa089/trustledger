import { defineConfig, devices } from '@playwright/test'

/**
 * `npm run e2e:live`: the @live specs against the deployed demo (Day 33 F5), never a local server.
 *   BASE_URL=https://<your-domain> TRUSTLEDGER_DEMO_USER_PASSWORD=<the public demo password> npm run e2e:live
 * Read-only: they sign in and look, but move no money (scripts/smoke.sh does one ₹1.00 transfer after each deploy).
 */
const baseURL = process.env.BASE_URL ?? ''
if (!baseURL.startsWith('https://')) {
  throw new Error('Set BASE_URL to the live demo, e.g. BASE_URL=https://trustledger.example.com')
}

export default defineConfig({
  testDir: './e2e',
  grep: /@live/,
  workers: 1,
  retries: 1,
  reporter: 'list',
  use: {
    baseURL,
    locale: 'en-IN',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
