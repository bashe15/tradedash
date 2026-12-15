# syntax=docker/dockerfile:1

# ---------- Stage 1: build ----------
FROM gradle:8.12-jdk21-alpine AS builder
WORKDIR /workspace
# Apple M4 (SME/SVE) workaround: JDK 21 crashes with SIGILL under Docker without this
ENV JAVA_TOOL_OPTIONS="-XX:UseSVE=0"

# Dependency layer (cached unless build files change)
COPY build.gradle.kts settings.gradle.kts ./
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle dependencies --no-daemon -q > /dev/null || true

COPY src ./src
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle bootJar --no-daemon -x test

# ---------- Stage 2: runtime ----------
FROM eclipse-temurin:21-jre-alpine AS runner
RUN apk add --no-cache wget \
 && addgroup -S spring && adduser -S spring -G spring
WORKDIR /app
COPY --from=builder --chown=spring:spring /workspace/build/libs/app.jar app.jar
USER spring:spring

EXPOSE 8080
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:UseSVE=0"

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
