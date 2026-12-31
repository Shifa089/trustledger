# Web image for the live demo (Day 33 F5, ADR 0024): Caddy with the production build of the React app in /srv.
# The Caddyfile is NOT baked in: infra/demo/docker-compose.demo.yml mounts infra/demo/Caddyfile, which serves /srv and
# proxies /api, /aml-api and /auth. Build from dev/frontend:
#   docker build -t trustledger/web:local .
#
# The VITE_* values are compiled into the bundle and are public (never a secret). The defaults are paths, which the
# app resolves against the domain it is served from (src/config.ts absoluteUrl), so one image works on any domain.
# Base images are pinned by digest like the Java images; the Node major matches .nvmrc.

ARG NODE_IMAGE=node:26-alpine@sha256:6bd9ab43c0ec0190ca7b2d193906cb8b7edf6e7f4afa43ddeccd6452710bffb5
ARG CADDY_IMAGE=caddy:2-alpine@sha256:003a97808e781aa9f7e75cc2f43d34d461099031faf5e20faefb9f61126836f0

FROM ${NODE_IMAGE} AS build
WORKDIR /app

# Lockfile first: the dependency layer stays cached while only source changes.
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund

COPY . .

ARG VITE_CORE_API_URL=/
ARG VITE_AML_API_URL=/aml-api
ARG VITE_OIDC_AUTHORITY=/auth/realms/demo
ARG VITE_OIDC_CLIENT_ID=trustledger-web
ARG VITE_GITHUB_URL=
ARG VITE_VIDEO_URL=
ARG VITE_DEMO_PASSWORD=
ENV VITE_CORE_API_URL=${VITE_CORE_API_URL} \
    VITE_AML_API_URL=${VITE_AML_API_URL} \
    VITE_OIDC_AUTHORITY=${VITE_OIDC_AUTHORITY} \
    VITE_OIDC_CLIENT_ID=${VITE_OIDC_CLIENT_ID} \
    VITE_GITHUB_URL=${VITE_GITHUB_URL} \
    VITE_VIDEO_URL=${VITE_VIDEO_URL} \
    VITE_DEMO_PASSWORD=${VITE_DEMO_PASSWORD}

# Lint, type-check and tests ran in CI's frontend job before any image is built; this is the build only.
RUN npm run build

FROM ${CADDY_IMAGE}

LABEL org.opencontainers.image.title="trustledger-web" \
      org.opencontainers.image.description="TrustLedger web app served by Caddy (live demo entry point)" \
      org.opencontainers.image.source="https://github.com/Shifa089/trustledger"

# Non-root like the Java images. Caddy keeps certificates in /data and its autosaved config in /config, so the
# user owns those two; the site files stay owned by root (read-only for the process). Binding 80/443 as non-root is
# allowed by the compose file (sysctl net.ipv4.ip_unprivileged_port_start=0).
RUN addgroup -S -g 10001 trustledger \
    && adduser -S -D -H -u 10001 -G trustledger -h /nonexistent -s /sbin/nologin trustledger \
    && chown -R 10001:10001 /data /config

COPY --from=build /app/dist/ /srv/

USER 10001:10001
