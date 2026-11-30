FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /projeto
COPY . .
RUN mvn -B -pl salas-service -am package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /projeto/salas-service/target/dependency/ lib/
COPY --from=build /projeto/salas-service/target/salas-service-1.0.jar app.jar
# stdout em UTF-8 para os acentos do menu aparecerem corretamente no terminal do container
ENTRYPOINT ["java", "-Dstdout.encoding=UTF-8", "-cp", "app.jar:lib/*", "salas.Main"]
