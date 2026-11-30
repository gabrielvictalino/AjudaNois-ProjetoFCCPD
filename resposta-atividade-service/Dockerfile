FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /projeto
COPY . .
RUN mvn -B -pl resposta-atividade-service -am package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /projeto/resposta-atividade-service/target/dependency/ lib/
COPY --from=build /projeto/resposta-atividade-service/target/resposta-atividade-service-1.0.jar app.jar
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "respostas.Main"]
