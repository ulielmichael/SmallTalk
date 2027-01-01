FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
COPY web web
RUN mvn -B -Pproduction -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home smalltalk && mkdir /data && chown smalltalk /data
USER smalltalk
ENV SMALLTALK_KEY_FILE=/data/master.key LAUNCH_BROWSER=false
VOLUME /data
COPY --from=build /build/target/smalltalk-*.jar /app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app.jar"]
