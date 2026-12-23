# The image contains the jar that Maven built and tested; this Dockerfile does not run Maven. Package first, from
# the repository root, then build:
#   ./scripts/build-images.sh notification-service        (or: ./mvnw -B -q package -DskipTests, then
#   docker build --build-arg BASE_IMAGE=<pin> -f services/notification-service/Dockerfile -t apexbank/notification-service:local .), <pin> as explained at ARG BASE_IMAGE below
# CI downloads the jars that the build-test job produced (scripts/ci-jars.sh). .dockerignore lets only
# services/*/target/<service>-*.jar into the build context. Without the jar, COPY below fails: package first.

# The base image is pinned once, in deploy/base-images/Dockerfile (tag and digest; Dependabot updates it there), and
# is passed in as BASE_IMAGE by scripts/build-images.sh, Docker Compose and CI (docs/ci/containers.md). There is no
# default on purpose: a build without it fails here instead of using a stale image, and a bumped pin takes effect
# in every service without editing this file. Directly: docker build --build-arg BASE_IMAGE="$(scripts/base-images.py get temurin)" ...
ARG BASE_IMAGE
FROM ${BASE_IMAGE} AS layers
WORKDIR /workspace
COPY services/notification-service/target/notification-service-*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# The runtime image: the same pinned base as above.
FROM ${BASE_IMAGE}
# OS packages are patched at build time: every Ubuntu security fix available when the image is built is applied in
# this one layer (docs/ci/containers.md). The apt lists are deleted again and no tool is added. The Trivy gate still
# decides whether the result is acceptable, and Dependabot still moves the base image pin.
RUN apt-get update \
 && apt-get -y upgrade --no-install-recommends \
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
