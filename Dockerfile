FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline -DskipTests

COPY src/main/ src/main/
RUN ./mvnw -B package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre-alpine
RUN apk upgrade --no-cache && addgroup -S app && adduser -S -G app app
WORKDIR /app

# Leave the JAR root-owned and read-only so the runtime user cannot modify it.
COPY --from=build /app/target/*.jar app.jar

USER app
EXPOSE 8080
# Match Maven runtime config so PostgreSQL 17 receives a canonical timezone name.
ENTRYPOINT ["java", "-Duser.timezone=UTC", "-jar", "/app/app.jar"]
