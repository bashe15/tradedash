# syntax=docker/dockerfile:1

# ---------- Stage 1: build ----------
# Build on the runner's own CPU: the jar is the same for every target platform
FROM --platform=$BUILDPLATFORM gradle:8.12-jdk21-alpine AS builder
WORKDIR /workspace
# Apple M4 (SME/SVE) workaround: JDK 21 crashes with SIGILL under Docker without UseSVE=0.
# UseSVE only exists on ARM JVMs, so IgnoreUnrecognizedVMOptions keeps x86 (CI runners, servers) starting.
ENV JAVA_TOOL_OPTIONS="-XX:+IgnoreUnrecognizedVMOptions -XX:UseSVE=0"

# Dependency layer (cached unless build files change)
COPY build.gradle.kts settings.gradle.kts ./
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle dependencies --no-daemon -q > /dev/null || true

COPY src ./src
COPY openapi.yaml ./
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle buildFatJar --no-daemon -x test

# ---------- Stage 2: runtime ----------
FROM eclipse-temurin:21-jre-alpine AS runner
RUN apk add --no-cache wget \
 && addgroup -S tradedash && adduser -S tradedash -G tradedash
WORKDIR /app
COPY --from=builder --chown=tradedash:tradedash /workspace/build/libs/app.jar app.jar
USER tradedash:tradedash

EXPOSE 8080
ENV JAVA_OPTS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+IgnoreUnrecognizedVMOptions -XX:UseSVE=0"

HEALTHCHECK --interval=15s --timeout=5s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:8080/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
