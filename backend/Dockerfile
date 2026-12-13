# REGISTRY lets you pull base images through a mirror, e.g. --build-arg REGISTRY=mirror.gcr.io/library/
ARG REGISTRY=
# ---- build ----
FROM ${REGISTRY}maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

# ---- run ----
FROM ${REGISTRY}eclipse-temurin:21-jre
RUN useradd --system --create-home --uid 10001 chaitalk && mkdir -p /data/files && chown -R chaitalk /data
USER chaitalk
WORKDIR /app
COPY --from=build /src/target/chaitalk-backend-*.jar app.jar
ENV STORAGE_DIR=/data/files JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
