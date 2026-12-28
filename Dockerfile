FROM maven:3.9.9-eclipse-temurin-21-alpine AS build

WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,id=cloud-storage-trkpo-maven,target=/root/.m2/repository,sharing=locked \
    mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache curl ffmpeg \
    && addgroup -S spring \
    && adduser -S spring -G spring
WORKDIR /app
COPY --from=build --chown=spring:spring \
    /workspace/target/cloud-storage-trkpo-0.0.1-SNAPSHOT.jar /app/app.jar
USER spring
EXPOSE 8080
# Cold Spring/JPA startup can exceed two minutes on a busy Docker host.
# A successful probe ends the grace period immediately.
HEALTHCHECK --interval=10s --timeout=3s --start-period=3m --retries=12 \
    CMD curl --fail --silent --show-error http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
