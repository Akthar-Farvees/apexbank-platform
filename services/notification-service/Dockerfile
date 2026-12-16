# Build from the repository root:
#   docker build -f services/notification-service/Dockerfile -t apexbank/notification-service:local .
FROM maven:3.9.16-eclipse-temurin-21-noble AS build
WORKDIR /workspace

# POMs first, so that dependencies are downloaded again only when a POM changes.
COPY pom.xml .
COPY common/pom.xml common/
COPY services/api-gateway/pom.xml services/api-gateway/
COPY services/identity-service/pom.xml services/identity-service/
COPY services/customer-service/pom.xml services/customer-service/
COPY services/loan-service/pom.xml services/loan-service/
COPY services/payment-service/pom.xml services/payment-service/
COPY services/notification-service/pom.xml services/notification-service/
# Slow, unreliable or rate-limiting Maven Central (HTTP 429 and 503): the resolver settings are in
# .mvn/maven.config, which every Maven call in the repository reads (local, CI and here). It retries 429 and 503
# with a growing delay (or the server's Retry-After, at most 60 s) and gives up on a silent connection after 60 s.
# The resolver may not retry a timeout, so each Maven call below is also repeated up to 3 times, after a pause;
# the artifacts it has already fetched stay in the cache mount.
# The cache mount is shared by all six service builds, so the dependencies are downloaded once (sharing=locked
# lets one build write to it at a time). It is not part of the image.
COPY .mvn/maven.config .mvn/
# Packaging the empty modules fetches the plugins and dependencies.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    for attempt in 1 2 3; do \
      mvn -B -q -pl services/notification-service -am package -Dmaven.test.skip=true -Dspring-boot.repackage.skip=true && break; \
      [ "$attempt" -lt 3 ] || exit 1; \
      echo "Maven failed (attempt $attempt of 3), trying again" >&2; sleep $((attempt * 60)); \
    done

COPY common/src common/src
COPY services/notification-service/src services/notification-service/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    for attempt in 1 2 3; do \
      mvn -B -q -pl services/notification-service -am clean package -DskipTests && break; \
      [ "$attempt" -lt 3 ] || exit 1; \
      echo "Maven failed (attempt $attempt of 3), trying again" >&2; sleep $((attempt * 60)); \
    done \
 && cp services/notification-service/target/notification-service-*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# Tag and digest: the digest decides what is used, the tag tells a reader which release it is.
FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443
# glibc 2.39-0ubuntu8.12 in this base has a HIGH vulnerability (Trivy, fixed in 8.13). Remove this line when
# a newer eclipse-temurin tag contains 8.13 or later. Only these three packages are upgraded; the apt lists are
# deleted again, and no tool is added.
RUN apt-get update \
 && apt-get install -y --no-install-recommends --only-upgrade libc6 libc-bin locales \
 && rm -rf /var/lib/apt/lists/*
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# One layer per group, the least frequently changed first
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER app
EXPOSE 8085
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
