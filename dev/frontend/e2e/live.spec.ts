import { expect, test } from '@playwright/test'

/**
 * Smoke suite for the deployed live demo (Day 33 F5): `npm run e2e:live` (playwright.live.config.ts). Checks what a
 * visitor sees and what must stay closed (infra/demo/Caddyfile). Read-only: no money moves.
 */
const password = process.env.TRUSTLEDGER_DEMO_USER_PASSWORD ?? ''

test.describe('@live live demo', () => {
  test('the landing page has the TEST MODE banner, the demo accounts and the shared password', async ({ page }) => {
    const response = await page.goto('/')

    expect(response?.status()).toBe(200)
    const headers = response?.headers() ?? {}
    expect(headers['strict-transport-security']).toContain('max-age=')
    expect(headers['content-security-policy']).toContain("frame-ancestors 'self'")
    expect(headers['x-content-type-options']).toBe('nosniff')
    expect(headers.server).toBeUndefined()

    await expect(page.getByRole('status', { name: 'Test mode' })).toContainText('TEST MODE: no real money')
    await expect(page.getByRole('cell', { name: 'customer1', exact: true })).toBeVisible()
    await expect(page.getByTestId('demo-password')).toBeVisible()
    if (password !== '') {
      await expect(page.getByTestId('demo-password')).toHaveText(password)
    }
  })

  test('health is public, everything else that is internal is closed', async ({ request }) => {
    const core = await request.get('/actuator/health')
    expect(core.status()).toBe(200)
    const health = (await core.json()) as Record<string, unknown>
    expect(health.status).toBe('UP')
    // Anonymous callers get the status (and group names) only: no components, no details (ADMIN tokens only).
    expect(health).not.toHaveProperty('components')
    expect(health).not.toHaveProperty('details')
    const aml = await request.get('/aml-api/actuator/health')
    expect(aml.status()).toBe(200)

    for (const path of [
      '/actuator/metrics',
      '/actuator/info',
      '/aml-api/actuator/metrics',
      '/auth/admin/',
      '/auth/admin/master/console/',
      '/auth/realms/master/protocol/openid-connect/certs',
      '/auth/realms/demo/account/',
    ]) {
      const response = await request.get(path, { maxRedirects: 0 })
      expect(response.status(), path).toBe(403)
    }
  })

  test('customer1 signs in through Keycloak and sees the wallet', async ({ page }) => {
    test.skip(password === '', 'Set TRUSTLEDGER_DEMO_USER_PASSWORD (the password on the landing page)')

    await page.goto('/')
    await page.getByRole('button', { name: 'Sign in' }).click()
    await expect(page).toHaveURL(/\/auth\/realms\/demo\//)
    await page.locator('#username').fill('customer1')
    await page.locator('#password').fill(password)
    await page.locator('#kc-login').click()

    await expect(page).toHaveURL(/\/customer$/)
    await expect(page.getByRole('heading', { level: 1, name: 'Customer dashboard' })).toBeVisible()
    await expect(page.getByTestId('username')).toHaveText('customer1')
    await expect(page.getByText("Couldn't load your profile")).toHaveCount(0)
    await expect(page.getByRole('status', { name: 'Test mode' })).toBeVisible()
  })
})
