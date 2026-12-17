# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-jammy@sha256:ced879f1b135348092f9d8b762c687a8956b836500a787932cd381807bf9dfb1 AS build

WORKDIR /app
COPY --chmod=755 gradlew ./
COPY settings.gradle.kts build.gradle.kts .editorconfig ./
COPY gradle ./gradle
COPY contracts/build.gradle.kts ./contracts/
COPY room-service/build.gradle.kts ./room-service/
COPY booking-service/build.gradle.kts ./booking-service/
COPY user-service/build.gradle.kts ./user-service/
COPY contracts/src ./contracts/src
COPY user-service/src ./user-service/src
RUN ./gradlew --no-daemon :user-service:bootJar
RUN java -Djarmode=tools -jar user-service/build/libs/app.jar extract --layers --destination /app/extracted

FROM eclipse-temurin:21-jre-jammy@sha256:f7031449f162393df65bb6337a5b91da32ea662eb4bb9c278d9007c6ea5c6142 AS runtime

WORKDIR /app
RUN groupadd --system booking && useradd --system --gid booking booking
COPY --from=build --chown=booking:booking /app/extracted/dependencies/ ./
COPY --from=build --chown=booking:booking /app/extracted/spring-boot-loader/ ./
COPY --from=build --chown=booking:booking /app/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=booking:booking /app/extracted/application/ ./
COPY --chmod=755 docker/railway/entrypoint.sh /app/entrypoint.sh
ENV BOOKING_SERVICE_KIND=users
USER booking
EXPOSE 9091
ENTRYPOINT ["/app/entrypoint.sh", "java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
