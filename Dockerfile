FROM eclipse-temurin:21-jre-alpine

RUN apk add --no-cache curl ffmpeg \
    && addgroup -S spring \
    && adduser -S spring -G spring
WORKDIR /app
COPY --chown=spring:spring target/cloud-storage-trkpo-0.0.1-SNAPSHOT.jar /app/app.jar
USER spring
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=12 \
    CMD curl --fail --silent http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
