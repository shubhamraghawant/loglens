FROM maven:3.9.6-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY common/src common/src
COPY log-query-api/pom.xml log-query-api/pom.xml
COPY log-query-api/src log-query-api/src

RUN mvn clean package -pl common,log-query-api -am -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S loglens && adduser -S loglens -G loglens
USER loglens

COPY --from=build /workspace/log-query-api/target/*.jar app.jar
EXPOSE 8093
ENTRYPOINT ["java", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-jar", "app.jar"]
