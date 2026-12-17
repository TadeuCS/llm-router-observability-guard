# syntax=docker/dockerfile:1
FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /app
# Camada de dependencias cacheavel: so invalida quando o pom.xml muda.
COPY pom.xml .
RUN mvn -B -ntp -q dependency:go-offline
COPY src ./src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
# curl e usado pelo healthcheck do docker-compose.
# hadolint ignore=DL3018
RUN apk add --no-cache curl \
    && addgroup -g 10001 -S app && adduser -u 10001 -S -G app app
COPY --from=build --chown=app:app /app/target/*.jar app.jar
USER 10001
EXPOSE 8080
# Limite da JVM relativo ao mem_limit do container (512m no compose).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD ["curl", "-fsS", "http://localhost:8080/actuator/health/readiness"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
