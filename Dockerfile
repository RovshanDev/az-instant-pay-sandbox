# Build the jar first, so the image contains exactly what the tests checked:
#   ./mvnw verify && docker build -t az-instant-pay-sandbox:local .
FROM eclipse-temurin:21-jre-alpine AS layers
WORKDIR /build
COPY target/az-instant-pay-sandbox-*.jar app.jar
# Libraries change rarely, our code often. In separate layers, a new version uploads only the small one.
RUN java -Djarmode=tools -jar app.jar extract --layers --destination out

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app -u 10001 app
WORKDIR /app
COPY --from=layers /build/out/dependencies/ ./
COPY --from=layers /build/out/snapshot-dependencies/ ./
COPY --from=layers /build/out/application/ ./
USER 10001
EXPOSE 8081
# The JVM sees the container's memory limit; the rest is for threads and class metadata.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=15s --timeout=3s --start-period=90s CMD wget -qO- http://127.0.0.1:8091/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
