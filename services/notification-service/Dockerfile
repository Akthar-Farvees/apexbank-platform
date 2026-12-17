# The image contains the jar that Maven built and tested; this Dockerfile does not run Maven. Package first, from
# the repository root, then build:
#   ./scripts/build-images.sh notification-service        (or: ./mvnw -B -q package -DskipTests, then
#   docker build -f services/notification-service/Dockerfile -t apexbank/notification-service:local .)
# CI downloads the jars that the build-test job produced (scripts/ci-jars.sh). .dockerignore lets only
# services/*/target/<service>-*.jar into the build context. Without the jar, COPY below fails: package first.

# Tag and digest: the digest decides what is used, the tag tells a reader which release it is. CI passes the
# same image from AWS ECR Public (--build-arg BASE_IMAGE, docs/ci/containers.md), so that no CI job pulls from Docker
# Hub; the digest is the same, so it is the same image. Local builds use the default.
ARG BASE_IMAGE=eclipse-temurin:21.0.13.1_2-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443
FROM ${BASE_IMAGE} AS layers
WORKDIR /workspace
COPY services/notification-service/target/notification-service-*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# The runtime image: the same pinned base as above.
FROM ${BASE_IMAGE}
# glibc 2.39-0ubuntu8.12 in this base has a HIGH vulnerability (Trivy, fixed in 8.13). Remove this line when
# a newer eclipse-temurin tag contains 8.13 or later. Only these three packages are upgraded; the apt lists are
# deleted again, and no tool is added.
RUN apt-get update \
 && apt-get install -y --no-install-recommends --only-upgrade libc6 libc-bin locales \
 && rm -rf /var/lib/apt/lists/*
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# One layer per group, the least frequently changed first
COPY --from=layers /workspace/extracted/dependencies/ ./
COPY --from=layers /workspace/extracted/spring-boot-loader/ ./
COPY --from=layers /workspace/extracted/snapshot-dependencies/ ./
COPY --from=layers /workspace/extracted/application/ ./
USER app
EXPOSE 8085
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
