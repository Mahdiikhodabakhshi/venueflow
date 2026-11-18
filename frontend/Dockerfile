FROM node:22-bookworm-slim AS build
WORKDIR /build

COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build -- --configuration production --output-path dist/containerized \
    && test -f dist/containerized/browser/index.html

FROM nginx:1.28-alpine
COPY nginx/default.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist/containerized/browser/ /usr/share/nginx/html/
EXPOSE 80
