FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY build.gradle settings.gradle gradlew ./
COPY gradle/wrapper/ gradle/wrapper/
COPY src/ src/
RUN chmod +x gradlew && ./gradlew --no-daemon bootJar

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
