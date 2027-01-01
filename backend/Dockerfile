FROM maven:3.9.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
# Dépendances dans leur propre couche : retéléchargées seulement si pom.xml change.
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src/ src/
RUN mvn -B package -DskipTests # guard-allow: Docker image build; full test suites run in CI jobs

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
# Un seul fichier correspond : le JAR d'origine, non exécutable, finit par « .jar.original ».
COPY --from=build /build/target/*.jar /app/app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
