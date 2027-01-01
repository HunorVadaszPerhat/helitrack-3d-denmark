# syntax=docker/dockerfile:1.7
# Multi-stage production image for HeliTrack 3D Denmark Frontend (React 19.3 + Vite 8 + CesiumJS 1.148)
# Build from repository root: docker build -f frontend/Dockerfile -t helitrack-frontend:local .

FROM node:22-alpine AS build
WORKDIR /workspace/frontend

COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/public ./public
COPY frontend/scripts ./scripts
COPY frontend/src ./src

RUN npm run build && npm run bundle:check

# The official image is rebuilt as soon as nginx publishes a security fix; the "unprivileged" variant
# lags behind by weeks. It starts as root by default, so the two changes below let it run without.
FROM nginx:1.30-alpine AS runtime
RUN sed -i -e '/^user /d' -e 's,^pid .*,pid /tmp/nginx.pid;,' /etc/nginx/nginx.conf \
  && chown -R nginx:nginx /var/cache/nginx
COPY --chown=nginx:nginx frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build --chown=nginx:nginx /workspace/frontend/dist /usr/share/nginx/html

# 101 is nginx. As a number, so that Kubernetes can check "runAsNonRoot".
USER 101
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/ >/dev/null || exit 1
