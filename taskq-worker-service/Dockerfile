# Build context is the repo root (`docker build -f taskq-worker-service/Dockerfile .`).
# No Docker CLI needed at runtime — docker-java talks to the mounted socket directly over HTTP.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY taskq-common taskq-common
COPY taskq-scheduler-service taskq-scheduler-service
COPY taskq-worker-service taskq-worker-service
RUN mvn -q -pl taskq-worker-service -am -DskipTests package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /workspace/taskq-worker-service/target/taskq-worker-service.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
