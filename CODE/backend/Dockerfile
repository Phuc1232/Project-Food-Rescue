# Runtime image only: build the jar first (CI job, or locally `sh ./gradlew bootJar`), then `docker build .`
# The architecture follows the build machine (arm64 on GitHub's ubuntu-24.04-arm runner and Apple Silicon).
FROM eclipse-temurin:21-jre

WORKDIR /app
COPY build/libs/foodrescue-backend.jar /app/app.jar

# Non-root; mounted data directories on the host are owned by this uid (see deploy/ec2-bootstrap.sh).
USER 10001:10001
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
