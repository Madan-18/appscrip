# syntax=docker/dockerfile:1
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY ops-platform/pom.xml ops-platform/pom.xml
COPY device-simulator/pom.xml device-simulator/pom.xml
RUN mvn -B -q dependency:go-offline || true

COPY ops-platform/src ops-platform/src
COPY device-simulator/src device-simulator/src
RUN mvn -B clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine AS device-simulator
WORKDIR /app
RUN addgroup -S sim && adduser -S sim -G sim
COPY --from=build /workspace/device-simulator/target/device-simulator-*.jar simulator.jar
RUN mkdir -p /app/buffers && chown -R sim:sim /app
USER sim
ENTRYPOINT ["java", "-jar", "/app/simulator.jar"]

FROM eclipse-temurin:21-jre-alpine AS ops-platform
WORKDIR /app
RUN addgroup -S ops && adduser -S ops -G ops
COPY --from=build /workspace/ops-platform/target/ops-platform-*.jar app.jar
RUN mkdir -p /app/data && chown -R ops:ops /app
USER ops
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=25s --retries=3 \
  CMD wget -qO- http://localhost:${PORT:-8080}/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
