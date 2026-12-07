# ---- build ----
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# root pom installed alone (-N = non-recursive) so modules can resolve their parent
COPY pom.xml pom.xml
#COPY integration-tests/pom.xml integration-tests/pom.xml
#descomentar la linea de copy en caso de que falle el build con el modulo hijo
RUN mvn -f pom.xml -B -q -N install

COPY debate-common-lib/pom.xml debate-common-lib/pom.xml
COPY debate-common-lib/src debate-common-lib/src
RUN mvn -f debate-common-lib/pom.xml -B -q install -DskipTests

COPY debate-service/pom.xml debate-service/pom.xml
RUN mvn -f debate-service/pom.xml -B -q dependency:go-offline
COPY debate-service/src debate-service/src
RUN mvn -f debate-service/pom.xml -B -q package -Dmaven.test.skip=true

# ---- runtime ----
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
COPY --from=build /build/debate-service/target/*-exec.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=UTC", "-jar", "app.jar"]