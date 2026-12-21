FROM mcr.microsoft.com/openjdk/jdk:21-ubuntu AS build
WORKDIR /build
ARG MAVEN_VERSION=3.9.11
COPY docker/Fetch.java /build/Fetch.java
RUN java /build/Fetch.java https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/${MAVEN_VERSION}/apache-maven-${MAVEN_VERSION}-bin.tar.gz /build/maven.tar.gz \
    && mkdir -p /opt/maven && tar -xzf /build/maven.tar.gz -C /opt/maven --strip-components=1
COPY pom.xml /build/src/pom.xml
RUN /opt/maven/bin/mvn -B -q -f /build/src/pom.xml dependency:go-offline || true
COPY src /build/src/src
RUN /opt/maven/bin/mvn -B -q -f /build/src/pom.xml -DskipTests package \
    && mkdir -p /out/app/tmp /out/app/home \
    && cp /build/src/target/invplan-api.jar /out/app/app.jar

FROM mcr.microsoft.com/openjdk/jdk:21-distroless
ENV TZ=Asia/Shanghai
COPY --from=build --chown=10001:10001 /out/app /app
USER 10001
EXPOSE 8080 27777
CMD ["-XX:MaxRAMPercentage=75", "-Djava.io.tmpdir=/app/tmp", "-Duser.home=/app/home", "-jar", "/app/app.jar"]
