# ---------- build ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Repositório Maven em cache persistente do BuildKit: downloads interrompidos por
# instabilidade de rede são retomados na próxima tentativa, sem recomeçar do zero.
ENV MAVEN_OPTS="-Daether.connector.http.retryHandler.count=5 -Daether.connector.requestTimeout=120000"

COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q clean package -DskipTests

# ---------- runtime ----------
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S app && adduser -S app -G app \
 && apk add --no-cache curl \
 && mkdir -p /var/lib/terranexo/midias && chown -R app:app /var/lib/terranexo

COPY --from=build /build/target/terranexo-api-*.jar app.jar

USER app
EXPOSE 8080

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"

HEALTHCHECK --interval=30s --timeout=3s --start-period=40s \
  CMD curl -fs http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
