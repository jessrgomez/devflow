# DevFlow in one image: the Vue app (built with Node) served by the Spring Boot API
# on the same origin, so sessions, CSRF and the live WebSocket need no extra proxy rules.
# Build: docker build -t devflow .    Run: see docker-compose.yml and DEPLOY.md.

# ---------- 1. Frontend: dist/ ----------
FROM node:22-alpine AS frontend
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY index.html vite.config.js ./
COPY public ./public
COPY src ./src
RUN npm run build

# ---------- 2. Backend: the runnable jar ----------
FROM eclipse-temurin:21-jdk AS backend
WORKDIR /build
COPY backend/mvnw backend/pom.xml ./
COPY backend/.mvn ./.mvn
# Line endings and the executable bit can be lost in a Windows checkout.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY backend/src ./src
RUN ./mvnw -q -B package -DskipTests && cp target/devflow-backend-*.jar app.jar

# ---------- 3. Runtime: a JRE, the jar and the app, as a non-root user ----------
FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home --uid 10001 devflow
WORKDIR /app
COPY --from=backend /build/app.jar app.jar
COPY --from=frontend /build/dist ./static
# Inside the container the API listens on all interfaces; publish the port only to a
# reverse proxy that serves HTTPS (DEPLOY.md). The demo data is off: prod profile.
ENV DEVFLOW_STATIC_DIR=/app/static \
    DEVFLOW_ADDRESS=0.0.0.0 \
    SPRING_PROFILES_ACTIVE=prod
USER devflow
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
