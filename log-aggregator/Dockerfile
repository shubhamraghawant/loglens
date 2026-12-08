FROM maven:3.9.6-eclipse-temurin-21-alpine AS build
WORKDIR /workspace

COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY common/src common/src
COPY log-aggregator/pom.xml log-aggregator/pom.xml
COPY log-aggregator/src log-aggregator/src

RUN mvn clean package -pl common,log-aggregator -am -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S loglens && adduser -S loglens -G loglens
USER loglens

COPY --from=build /workspace/log-aggregator/target/*.jar app.jar
EXPOSE 8092
ENTRYPOINT ["java", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-jar", "app.jar"]
