# REGISTRY lets you pull base images through a mirror, e.g. --build-arg REGISTRY=mirror.gcr.io/library/
ARG REGISTRY=
# ---- build the static site ----
FROM ${REGISTRY}node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

# ---- Nginx: serves the site, balances API + WebSocket across the backends ----
FROM ${REGISTRY}nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
