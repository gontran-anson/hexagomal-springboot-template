# syntax=docker/dockerfile:1
# Image de production (docs/EXPLOITATION.md) : docker build -t api . && docker run -p 8080:8080 -p 8081:8081 api
# Java : la même version que <java.version> du pom.xml (et que la CI).

FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY . .
# Les tests tournent dans la CI, avant : ici, on construit seulement. Le cache garde les dépendances entre deux builds.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
    && cp launcher/target/*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination layers

FROM eclipse-temurin:25-jre-alpine
RUN adduser -S -u 1001 app
WORKDIR /app
# Une couche par rythme de changement : les dépendances (rarement) avant le code (à chaque version).
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
RUN chown app /app
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75" \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs
# 8080 : l'API ; 8081 : sondes et métriques (jamais exposé publiquement).
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
