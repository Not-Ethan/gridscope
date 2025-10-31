# Stage 1: Build
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -q
COPY src/ src/
RUN mvn package -DskipTests -q

# Stage 2: Runtime
FROM eclipse-temurin:21-jre-jammy AS runtime
RUN useradd -u 1000 -r gridscope
WORKDIR /app
COPY --from=builder /build/target/gridscope.jar gridscope.jar
USER gridscope
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/gridscope.jar"]
