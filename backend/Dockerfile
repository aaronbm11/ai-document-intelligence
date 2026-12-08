# Imagen del backend para la demo local con Docker Compose (add-persistence-docker, decisión 10 del diseño).
# Los tests no se ejecutan aquí porque necesitan Docker (Testcontainers): se ejecutan con ./mvnw verify.
# Sin claves ni contraseñas: la clave del LLM y las credenciales de PostgreSQL llegan en tiempo de ejecución.

# --- Etapa build: Maven con Temurin 21 ---
FROM maven:3.9.14-eclipse-temurin-21 AS build
WORKDIR /build
# Primero el wrapper y el pom, para que la descarga de dependencias quede en caché mientras no cambien.
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline
COPY src src
# Deja en target/ un único jar ejecutable (sin el .jar.original del repackage) para copiarlo sin fijar su nombre.
RUN ./mvnw -B -DskipTests package \
    && rm -f target/*.jar.original \
    && test "$(ls target/*.jar | wc -l)" -eq 1

# --- Etapa final: Temurin 21 JRE sobre Ubuntu, con Tesseract en español ---
FROM eclipse-temurin:21.0.9_10-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-spa \
    && rm -rf /var/lib/apt/lists/*
RUN groupadd --system --gid 10001 docintel \
    && useradd --system --uid 10001 --gid docintel --no-create-home --shell /usr/sbin/nologin docintel
WORKDIR /app
COPY --from=build /build/target/*.jar /app/app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
