FROM eclipse-temurin:21-jdk AS builder
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q dependency:go-offline
COPY src ./src
RUN ./mvnw -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS runner
WORKDIR /app
COPY --from=builder /build/target/*.jar app.jar
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 3000
ENTRYPOINT ["java", "-jar", "app.jar"]
