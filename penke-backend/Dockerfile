# Motor de Penké Web (Cloud Run): solo la firma en dos pasos (com.nekateklabs.penke.web.WebServer).
# El servidor de escritorio (BackendServer) va en el mismo jar pero aquí no se ejecuta.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/penke-backend.jar /app/penke-backend.jar
RUN useradd --system --uid 10001 penke
USER penke
ENV PORT=8080
# Memoria acotada para el contenedor de Cloud Run; sin archivos temporales del documento.
CMD ["java", "-XX:MaxRAMPercentage=75", "-Djava.awt.headless=true", "-cp", "/app/penke-backend.jar", "com.nekateklabs.penke.web.WebServer"]
