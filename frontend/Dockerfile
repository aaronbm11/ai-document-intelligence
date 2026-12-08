# Imagen de la web para la demo local con Docker Compose (add-web-ui, decisión 9 del diseño).
# Sin claves ni contraseñas: la web solo habla con la API, a través del proxy de nginx.conf.

# --- Etapa build: Node construye los ficheros estáticos ---
FROM node:26.14.0-alpine3.25 AS build
WORKDIR /build
# Primero el lockfile, para que las dependencias queden en caché mientras no cambien.
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# --- Etapa final: nginx sirve la web y hace de proxy de /api ---
FROM nginx:1.30.8-alpine-slim
COPY nginx.conf security-headers.conf /etc/nginx/
COPY --from=build /build/dist /usr/share/nginx/html
USER nginx
EXPOSE 8080
ENTRYPOINT ["nginx"]
CMD []
