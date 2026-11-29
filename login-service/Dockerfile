FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /projeto
COPY . .
RUN mvn -B -pl login-service -am package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /projeto/login-service/target/dependency/ lib/
COPY --from=build /projeto/login-service/target/login-service-1.0.jar app.jar
ENTRYPOINT ["java", "-cp", "app.jar:lib/*", "login.Main"]
