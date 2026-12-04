# The application archive is built on the host by `mvn clean verify` and only unpacked here: a Maven
# stage inside the image would run the whole harness again without the Git history it reads.
#
# The first stage splits the archive along its layers, so a change to this project alone rewrites the
# last and smallest of them rather than the whole image.
FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS layers
WORKDIR /layers
COPY target/starter-*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
RUN addgroup -S -g 10001 starter && adduser -S -u 10001 -G starter starter
WORKDIR /application
COPY --from=layers --chown=10001:10001 /layers/extracted/dependencies/ ./
COPY --from=layers --chown=10001:10001 /layers/extracted/spring-boot-loader/ ./
COPY --from=layers --chown=10001:10001 /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers --chown=10001:10001 /layers/extracted/application/ ./
# The certificate authorities of Amazon RDS, against which the application verifies the database it connects to.
COPY certs/rds-global-bundle.pem /application/certs/rds-global-bundle.pem
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --retries=3 CMD ["wget", "--quiet", "--spider", "http://127.0.0.1:8080/actuator/health"]
ENTRYPOINT ["java", "-Dpdfbox.fontcache=/tmp", "-jar", "application.jar"]
