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
RUN DB_PASSWORD=unused PAYMENT_WEBHOOK_SECRET=unused \
    JWT_SECRET=placeholder-used-only-while-building-the-class-archive-0000000000 \
    java -XX:ArchiveClassesAtExit=classes.jsa -XX:+UseSerialGC \
    -Dspring.context.exit=onRefresh \
    -Dspring.flyway.enabled=false \
    -Dspring.jpa.hibernate.ddl-auto=none \
    -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
    -Dspring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect \
    -jar tomato-live.jar > /dev/null && test -s classes.jsa
USER tomato
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-XX:SharedArchiveFile=classes.jsa", "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC", "-jar", "tomato-live.jar"]
