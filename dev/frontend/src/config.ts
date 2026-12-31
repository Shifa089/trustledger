/**
 * Build-time settings from VITE_* variables (see .env.example). They end up in the browser bundle, so none of them
 * is a secret: trustledger-web is a public OIDC client.
 */
export interface AppConfig {
  coreApiUrl: string
  amlApiUrl: string
  oidcAuthority: string
  oidcClientId: string
  githubUrl: string | undefined
  videoUrl: string | undefined
  /** The live demo's shared password of the demo users, shown on the landing page (public by design); unset locally. */
  demoPassword: string | undefined
}

/**
 * A value starting with "/" is a path on the site that serves the app: the live demo (infra/demo/Caddyfile) puts the
 * app, both APIs and Keycloak behind one domain, so its build uses "/", "/aml-api" and "/auth/realms/demo", and the
 * same image works on any domain. Absolute URLs are kept as they are. Trailing slashes are dropped, so "/" becomes
 * the origin itself.
 */
export function absoluteUrl(value: string, origin: string): string {
  const url = value.startsWith('/') ? origin + value : value
  return url.replace(/\/+$/, '')
}

/**
 * `npm run dev` works out of the box against the local stack (infra/docker-compose.yml, both apps with the local
 * profile). A production build has no defaults: a missing value fails at startup instead of calling localhost.
 */
const LOCAL_DEFAULTS: Partial<Record<string, string>> = {
  VITE_CORE_API_URL: 'http://localhost:8080',
  VITE_AML_API_URL: 'http://localhost:8081',
  VITE_OIDC_AUTHORITY: 'http://localhost:8180/realms/trustledger',
  VITE_OIDC_CLIENT_ID: 'trustledger-web',
}

function required(name: string, value: string | undefined): string {
  const given = value === undefined || value.trim() === '' ? undefined : value
  const resolved = given ?? (import.meta.env.DEV ? LOCAL_DEFAULTS[name] : undefined)
  if (resolved === undefined) {
    throw new Error(`${name} is not set; copy frontend/.env.example to frontend/.env.local`)
  }
  return absoluteUrl(resolved.trim(), window.location.origin)
}

function optional(value: string | undefined): string | undefined {
  return value === undefined || value.trim() === '' ? undefined : value.trim()
}

export const config: AppConfig = {
  coreApiUrl: required('VITE_CORE_API_URL', import.meta.env.VITE_CORE_API_URL),
  amlApiUrl: required('VITE_AML_API_URL', import.meta.env.VITE_AML_API_URL),
  oidcAuthority: required('VITE_OIDC_AUTHORITY', import.meta.env.VITE_OIDC_AUTHORITY),
  oidcClientId: required('VITE_OIDC_CLIENT_ID', import.meta.env.VITE_OIDC_CLIENT_ID),
  githubUrl: optional(import.meta.env.VITE_GITHUB_URL),
  videoUrl: optional(import.meta.env.VITE_VIDEO_URL),
  demoPassword: optional(import.meta.env.VITE_DEMO_PASSWORD),
}
