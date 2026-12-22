FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sh mvnw -q -B dependency:go-offline
COPY src src
RUN sh mvnw -q -B package -DskipTests && java -Djarmode=tools -jar target/tomato-live.jar extract --destination app

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system tomato
COPY --from=build /build/app/lib lib
COPY --from=build /build/app/tomato-live.jar .
USER tomato
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "tomato-live.jar"]
