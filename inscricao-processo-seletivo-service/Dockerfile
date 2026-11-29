FROM eclipse-temurin:21-jre

WORKDIR /app

COPY target/dependency/ lib/
COPY target/inscricao-processo-seletivo-service-1.0-SNAPSHOT.jar app.jar

ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "inscricao.Main"]
