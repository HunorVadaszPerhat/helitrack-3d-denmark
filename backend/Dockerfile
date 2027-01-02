# syntax=docker/dockerfile:1.7
# Multi-stage production image for HeliTrack 3D Denmark Backend (Java 25 LTS / Spring Boot 4.2.1)
# Build from repository root: docker build -f backend/Dockerfile -t helitrack-backend:local .

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Copy Maven wrapper and POM first for dependency layer caching.
COPY backend/.mvn backend/.mvn
COPY backend/mvnw backend/pom.xml backend/
RUN chmod +x backend/mvnw && cd backend && ./mvnw -B dependency:go-offline

# Copy backend source and Danish scenario definitions packaged into classpath resources.
COPY simulator/scenarios simulator/scenarios
COPY backend/src backend/src

RUN cd backend && ./mvnw -B -DskipTests package && cp target/helitrack-backend-*.jar /workspace/app.jar

FROM eclipse-temurin:25-jre AS runtime
WORKDIR /app

# Run strictly as a non-root user.
RUN groupadd --system helitrack && useradd --system --gid helitrack --no-create-home helitrack
# Signed checkpoints of the audit trail (Sub-Task 3.6.4). Mount a volume, or they end with the container.
RUN mkdir -p /data/audit && chown helitrack:helitrack /data/audit
VOLUME /data/audit
COPY --from=build --chown=helitrack:helitrack /workspace/app.jar /app/app.jar

USER helitrack:helitrack
EXPOSE 8080

ENV BACKEND_BIND_ADDRESS=0.0.0.0 \
    BACKEND_PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

HEALTHCHECK --interval=15s --timeout=3s --start-period=20s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health/liveness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
