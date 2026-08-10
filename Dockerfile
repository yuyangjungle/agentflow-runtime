FROM eclipse-temurin:17-jre

WORKDIR /app
COPY target/agentflow-runtime-0.1.0-SNAPSHOT.jar app.jar

RUN useradd --system --uid 10001 agentflow
USER 10001

EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
