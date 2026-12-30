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

FROM nginxinc/nginx-unprivileged:1.27-alpine AS runtime
COPY --chown=nginx:nginx frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build --chown=nginx:nginx /workspace/frontend/dist /usr/share/nginx/html

EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/ >/dev/null || exit 1
