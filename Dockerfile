FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package dependency:copy-dependencies \
        -DincludeScope=runtime \
        -DoutputDirectory=target/lib

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY --from=build /build/target/metrix-*.jar /app/app.jar
COPY --from=build /build/target/lib /app/lib

ENV DAO_MODE=JDBC
ENV API_PORT=8080

EXPOSE 8080

ENTRYPOINT ["java", "-cp", "/app/app.jar:/app/lib/*", "sk.upjs.ics.metrix.rest.server.MetrixRestServerMain"]
