# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -q -Dmaven.test.skip=true package
RUN for name in gateway identity catalog order search; do \
      mkdir -p /apps/$name && cp services/$name/target/$name-*.jar /apps/$name/app.jar && \
      java -Djarmode=tools -jar /apps/$name/app.jar extract --layers --destination /apps/$name/out; \
    done

FROM eclipse-temurin:21-jre-alpine
ARG SERVICE
# A imagem base demora a receber as correÃ§Ãµes que o Alpine jÃ¡ publicou.
RUN apk upgrade --no-cache && addgroup -S app && adduser -S app -G app && mkdir -p /media && chown app:app /media
WORKDIR /app
COPY --from=build /apps/${SERVICE}/out/dependencies/ ./
COPY --from=build /apps/${SERVICE}/out/spring-boot-loader/ ./
COPY --from=build /apps/${SERVICE}/out/snapshot-dependencies/ ./
COPY --from=build /apps/${SERVICE}/out/application/ ./
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
