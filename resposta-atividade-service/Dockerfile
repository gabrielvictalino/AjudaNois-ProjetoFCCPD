FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /projeto
COPY pom.xml ./
COPY entidades/pom.xml entidades/pom.xml
COPY cliente/pom.xml cliente/pom.xml
COPY cordenador-gerenciamento-service/pom.xml cordenador-gerenciamento-service/pom.xml
COPY login-service/pom.xml login-service/pom.xml
COPY mensageria-simplificada mensageria-simplificada
COPY resposta-atividade-service resposta-atividade-service
RUN mvn -B -pl resposta-atividade-service -am package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /projeto/resposta-atividade-service/target/dependency/ lib/
COPY --from=build /projeto/resposta-atividade-service/target/resposta-atividade-service-1.0.jar app.jar
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "respostas.Main"]
