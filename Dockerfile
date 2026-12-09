# Multi-stage build for any backend service:  docker build --build-arg SERVICE=content-service -t my-website/content-service .
# Stage 1 compiles from source (no pre-built jars needed); stage 2 is a small JRE image running as a non-root user.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
COPY common/pom.xml common/
COPY gateway-service/pom.xml gateway-service/
COPY auth-service/pom.xml auth-service/
COPY content-service/pom.xml content-service/
COPY engagement-service/pom.xml engagement-service/
COPY social-service/pom.xml social-service/
ARG SERVICE
# Download dependencies in their own layer (re-used while the poms don't change)
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${SERVICE} -am dependency:go-offline -DskipTests || true
COPY common/src common/src
COPY ${SERVICE}/src ${SERVICE}/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${SERVICE} -am package -DskipTests \
 && cp ${SERVICE}/target/${SERVICE}-1.0.0.jar /app.jar

FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app app \
 && apk add --no-cache wget \
 && mkdir -p /data/uploads /data/attachments && chown -R app:app /data
USER app
WORKDIR /app
COPY --from=build /app.jar app.jar
# Memory is set per service by JAVA_OPTS in docker-compose.prod.yml (explicit -Xmx, never a % of the host's RAM).
ENV JAVA_OPTS="-Xmx192m -Xss512k -XX:+UseSerialGC -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Djava.security.egd=file:/dev/./urandom -jar /app/app.jar"]
