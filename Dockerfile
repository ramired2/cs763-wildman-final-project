# syntax=docker/dockerfile:1

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build

COPY functional-codebase/pom.xml ./pom.xml
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B dependency:go-offline

COPY functional-codebase/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B package && \
    mv target/*.jar target/app.jar

FROM eclipse-temurin:25-jre-jammy AS runtime
WORKDIR /app

RUN groupadd --system --gid 10001 appuser && \
    useradd --system --uid 10001 --gid appuser --home-dir /nonexistent \
      --shell /usr/sbin/nologin appuser && \
    mkdir -p /app/data && chown -R appuser:appuser /app

COPY --from=build --chown=appuser:appuser /build/target/app.jar /app/app.jar

USER 10001:10001
VOLUME ["/app/data"]
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
