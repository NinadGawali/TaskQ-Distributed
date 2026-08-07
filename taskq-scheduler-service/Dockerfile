# Build context is the repo root (`docker build -f taskq-scheduler-service/Dockerfile .`)
# because the Maven reactor build needs the sibling taskq-common module.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY taskq-common taskq-common
COPY taskq-scheduler-service taskq-scheduler-service
COPY taskq-worker-service taskq-worker-service
RUN mvn -q -pl taskq-scheduler-service -am -DskipTests package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /workspace/taskq-scheduler-service/target/taskq-scheduler-service.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
