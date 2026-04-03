# ==============================================================================
# Stage 1: Builder
# Build the application using Eclipse Temurin JDK 25
# ==============================================================================
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk-alpine AS builder

# Set the working directory inside the builder container
WORKDIR /app

# Copy the Gradle wrapper and build files first (for better caching)
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts .
COPY settings.gradle.kts .

# Ensure the gradlew script is executable
RUN chmod +x ./gradlew

# Download dependencies (this layer will be cached if dependencies don't change)
RUN ./gradlew dependencies --no-daemon

# Copy the application source code
COPY src src

# Build the application (create the JAR)
# Skipping tests to speed up container builds (tests should run in CI pipeline)
RUN ./gradlew bootJar --no-daemon -x test

# ==============================================================================
# Stage 2: Runtime
# Create the final lightweight image
# ==============================================================================
FROM eclipse-temurin:25-jre-alpine

# Create a non-root user for security
RUN addgroup -S spring && adduser -S spring -G spring
USER spring:spring

# Set the working directory
WORKDIR /app

# Copy the built JAR file from the builder stage
# (The wildcard *.jar handles version changes in the filename automatically)
COPY --from=builder /app/build/libs/*.jar app.jar

# Expose the standard Spring Boot port
EXPOSE 8080

# Environment variables
# Activate the 'prod' profile by default
ENV SPRING_PROFILES_ACTIVE=prod

# JVM options for container-optimized performance
# You can override these at runtime if needed
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseCompactObjectHeaders -XX:+UseZGC -XX:+ExitOnOutOfMemoryError --enable-native-access=ALL-UNNAMED"

# Run the application
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]