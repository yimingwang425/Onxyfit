# The website, with the web part of the app, behind Caddy, which also gets the certificates
FROM node:22-alpine AS build
ARG NPM_REGISTRY=https://registry.npmjs.org
WORKDIR /app
COPY mobile/app/package.json mobile/app/package-lock.json ./
RUN npm ci --registry "$NPM_REGISTRY"
COPY mobile/app .
RUN npm run build:web

FROM caddy:2-alpine
COPY deploy/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /app/www /srv
