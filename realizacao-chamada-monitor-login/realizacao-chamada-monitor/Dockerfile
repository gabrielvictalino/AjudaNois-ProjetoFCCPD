FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /projeto
COPY . .
RUN mvn -B -pl mensageria-simplificada -am install -Dmaven.test.skip=true \
 && mvn -B -f realizacao-chamada-monitor-login/realizacao-chamada-monitor/pom.xml package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /projeto/realizacao-chamada-monitor-login/realizacao-chamada-monitor/target/dependency/ lib/
COPY --from=build /projeto/realizacao-chamada-monitor-login/realizacao-chamada-monitor/target/realizacao-chamada-monitor-1.0-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-Dstdout.encoding=UTF-8", "-cp", "app.jar:lib/*", "Main"]
