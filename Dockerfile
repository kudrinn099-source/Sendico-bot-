FROM ://microsoft.com
WORKDIR /app
COPY pom.xml .
RUN mkdir -p src/main/java
COPY SendicoSniper.java src/main/java/
RUN mvn clean package -DskipTests
CMD ["java", "-jar", "target/sendico-bot-1.0.jar"]
