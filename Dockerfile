FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mkdir -p src/main/java
COPY SendicoSniper.java src/main/java/
RUN mvn clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/target/sendico-bot-1.0.jar app.jar
CMD ["java", "-jar", "app.jar"]
