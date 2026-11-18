# syntax=docker/dockerfile:1

# Stage 1: build the Spring Boot application
FROM eclipse-temurin:21-jdk-jammy AS build

WORKDIR /build

# Copy Maven configuration first to reuse dependency layers
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./

RUN chmod +x mvnw

# Cache downloaded Maven artifacts between builds
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp dependency:go-offline

# Copy application code and resources
COPY src/ src/

# Package the application and require exactly one JAR
# Tests must run separately or in CI
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -Dmaven.test.skip=true package \
    && set -- target/*.jar \
    && test "$#" -eq 1 \
    && test -f "$1" \
    && cp "$1" /build/venueflow.jar

# Stage 2: run the packaged application
FROM eclipse-temurin:21-jre-jammy

WORKDIR /app

COPY --from=build /build/venueflow.jar /app/venueflow.jar

# Run without root privileges
USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/venueflow.jar"]