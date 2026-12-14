# Multi-stage build for Viglet Dumont ES.
# Builds straight from THIS repository's working tree (the Docker build context).
# The Dockerfile lives in the repo, so there is nothing to clone — the source is
# already here. See .dockerignore for what is kept out of the context (target/,
# node_modules, ...); .git is kept so the git-commit-id plugin can stamp the
# build version.
#
# Java 21 (NOT 25): embedded Artemis 2.43.0 (via Netty) crashes on Java 25 with
# "Cannot clean arbitrary ByteBuffer instances" (CleanerJava25) while loading its
# NIO journal, which takes down the broker and every JMS listener.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
ARG CACHE_BUST=none
# The Node that frontend-maven-plugin downloads (v26) links against libatomic, which the
# temurin JDK image does not ship; without it `pnpm install` exits 127 (D252).
RUN apt-get update && apt-get install -y --no-install-recommends libatomic1 \
    && rm -rf /var/lib/apt/lists/*
COPY . .
RUN chmod +x mvnw
# Build the connector + all connector plugins (samples excluded). The frontend
# (dumont-react) is built by the connector-app module via the frontend Maven
# plugin. Caches speed up rebuilds; nothing is fetched from the project's own
# Git remote.
RUN --mount=type=cache,target=/root/.m2 \
    --mount=type=cache,target=/src/dumont-react/node_modules \
    --mount=type=cache,target=/src/dumont-react/node \
    ./mvnw clean package -DskipTests \
    -pl '!aem/aem-plugin-sample,!assets/assets-plugin-sample,!db/db-plugin-sample,!web-crawler/wc-plugin-sample' 2>&1
# Stage every connector plugin into one directory (D91). A plugin is any `<connector>/*-plugin`
# module, so a new connector reaches the image without a line here — catalog-plugin was once
# built and never copied. The loop fails the build when a plugin module produced no jar,
# rather than shipping an image that silently lacks it. maven-shade leaves the unshaded jar
# beside it as original-<name>-plugin.jar, which the glob also matches, so it is skipped.
RUN mkdir -p /plugins \
    && for module in /src/*/*-plugin; do \
         [ -f "$module/pom.xml" ] || continue; \
         jar=$(ls "$module"/target/*-plugin.jar 2>/dev/null | grep -v '/original-' | head -n 1); \
         if [ -z "$jar" ]; then echo "No plugin jar built for $module" >&2; exit 1; fi; \
         cp "$jar" /plugins/; \
       done \
    && ls /plugins

FROM eclipse-temurin:21-jre
ARG CACHE_BUST=none
LABEL org.opencontainers.image.revision=$CACHE_BUST
# Tesseract for OCR (D383): Tika runs it on images and on PDF pages with no text layer
# (D357), and without the binary a scanned page is indexed empty without a word. English and
# Portuguese language data ship with it; a source's OCR card picks them, e.g. `por+eng`.
RUN apt-get update && apt-get install -y --no-install-recommends \
        tesseract-ocr tesseract-ocr-eng tesseract-ocr-por \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -r java && useradd -r -g java -u 1001 java
WORKDIR /app
COPY --from=build /src/connector/connector-app/target/dumont-connector.jar app.jar
# Bundle every connector plugin staged above (AEM, EDS, DB, Web Crawler, Assets,
# Catalog, ...) so a single image supports all connector types at once. They are
# added to the application classpath at startup via Spring Boot's PropertiesLauncher
# `loader.path`, which lets each plugin's Spring components be discovered and
# several plugins coexist.
COPY --from=build /plugins/ /app/libs/
RUN mkdir -p /app/store && chown -R java:java /app
USER java
VOLUME ["/app/store"]
EXPOSE 2720
ENV JAVA_OPTS="-Xmx512m -Xms512m"
ENV DEBUG_OPTS=""
# LOADER_PATH points PropertiesLauncher at the bundled connector plugins.
ENV LOADER_PATH="/app/libs"
# No -Dlogging.config here (D86). It used to pin the console-only profile, which switches the
# indexing log off — and a -D system property outranks the mounted dumont-connector.properties,
# so the log could not be enabled in a container at all. Every profile now writes to the console,
# so stdout for the orchestrator costs nothing; dumont.logging.engine picks the profile (D85).
ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS} ${DEBUG_OPTS} -Djava.security.egd=file:/dev/./urandom -Dloader.path=${LOADER_PATH} -jar /app/app.jar"]
