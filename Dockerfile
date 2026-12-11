# syntax=docker/dockerfile:1
# Acorn & Atlas Support Desk. Built by `docker compose up --build` (see compose.yaml).
# Tests run outside Docker (`./mvnw -q test`); the image only packages the app.

FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY src src
# The cache mount keeps Maven's downloads between builds
# `sh` so a checkout without the executable bit still builds
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -q -B -DskipTests package \
    && cp target/support-*.jar /build/app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system bookshop && useradd --system --gid bookshop --home-dir /app bookshop
WORKDIR /app
# H2 database and checkpoints (./data/bookshop, ./data/checkpoints). Created here so the named
# volume mounted on it starts out owned by the app user.
RUN mkdir -p /app/data/checkpoints && chown -R bookshop:bookshop /app
COPY --from=build --chown=bookshop:bookshop /build/app.jar app.jar
USER bookshop
EXPOSE 8080
# compose.yaml caps the container at 768 MB: most of it for the heap
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
