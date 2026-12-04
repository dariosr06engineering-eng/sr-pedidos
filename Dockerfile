# Imagen del backend (que también sirve la web y el panel).
# Se construye desde la raíz del repositorio: docker compose up --build

# ---------- 1. Compilar con Maven ----------
FROM maven:3.9-eclipse-temurin-17 AS compilacion
WORKDIR /build

# Primero solo el pom.xml: así Docker reutiliza las dependencias descargadas
# mientras no cambie el pom (las siguientes compilaciones son mucho más rápidas).
COPY backend/pom.xml .
RUN mvn -q -B dependency:go-offline

COPY backend/src ./src
# Los tests se pasan aparte (mvn test), no al construir la imagen.
RUN mvn -q -B package -DskipTests \
    && cp target/backend-*.jar /build/app.jar

# ---------- 2. Imagen final: solo Java (JRE) + la aplicación + la web ----------
FROM eclipse-temurin:17-jre
WORKDIR /app

# Usuario sin privilegios (la aplicación no corre como root)
RUN groupadd --system app && useradd --system --gid app --home /app app \
    && mkdir -p /app/informes && chown app:app /app/informes

COPY --from=compilacion /build/app.jar /app/app.jar
COPY frontend /app/frontend

ENV TZ=Europe/Madrid \
    FRONTEND_DIR=file:/app/frontend/ \
    INFORMES_DIR=/app/informes

USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
