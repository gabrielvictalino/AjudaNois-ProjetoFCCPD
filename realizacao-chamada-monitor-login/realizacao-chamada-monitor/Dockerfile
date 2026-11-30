FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/dependency/ lib/
COPY target/realizacao-chamada-monitor-1.0-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "Main"]
