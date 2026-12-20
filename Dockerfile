FROM gradle:jdk26-noble AS build

USER root
RUN mkdir -p /workspace && chown -R gradle:gradle /workspace
USER gradle
WORKDIR /workspace

COPY --chown=gradle:gradle gradlew settings.gradle build.gradle ./
COPY --chown=gradle:gradle gradle ./gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null

COPY --chown=gradle:gradle src ./src
RUN ./gradlew --no-daemon bootJar \
    && mkdir -p /workspace/dist \
    && cp "$(find /workspace/build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' | head -n 1)" /workspace/dist/app.jar

FROM eclipse-temurin:26-jre-noble

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app \
    && mkdir -p /app \
    && chown app:app /app

WORKDIR /app

COPY --from=build --chown=app:app /workspace/dist/app.jar app.jar

USER app

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
