# The application archive is built on the host by `mvn clean verify` and only unpacked here: a Maven
# stage inside the image would run the whole harness again without the Git history it reads.
#
# The first stage splits the archive along its layers, so a change to this project alone rewrites the
# last and smallest of them rather than the whole image.
#
# A distroless image holds the JRE of Temurin and the libraries it needs, without a shell or a package manager. So few
# packages leave little for a vulnerability to be found in, and the image is rebuilt soon after Debian fixes one.
# Without a shell, the archive is split by a command in its JSON form, in the one directory every user may write to.
FROM gcr.io/distroless/java25-debian13:nonroot@sha256:1824306a43ade0e23658a606e8b6bd4422778a5e5d437cfc7c4035dce32396ca AS layers
COPY target/starter-*.jar /tmp/application.jar
RUN ["java", "-Djarmode=tools", "-jar", "/tmp/application.jar", "extract", "--layers", "--destination", "/tmp/extracted"]

FROM gcr.io/distroless/java25-debian13:nonroot@sha256:1824306a43ade0e23658a606e8b6bd4422778a5e5d437cfc7c4035dce32396ca
WORKDIR /application
COPY --from=layers --chown=10001:10001 /tmp/extracted/dependencies/ ./
COPY --from=layers --chown=10001:10001 /tmp/extracted/spring-boot-loader/ ./
COPY --from=layers --chown=10001:10001 /tmp/extracted/snapshot-dependencies/ ./
COPY --from=layers --chown=10001:10001 /tmp/extracted/application/ ./
# The certificate authorities of Amazon RDS, against which the application verifies the database it connects to.
COPY certs/rds-global-bundle.pem /application/certs/rds-global-bundle.pem
# The user has no home directory, so the fonts a PDF page is drawn with are cached in the temporary one.
ENV XDG_CACHE_HOME=/tmp
USER 10001:10001
EXPOSE 8080
# The image sets no HEALTHCHECK, since it holds no HTTP client. What runs the container asks the application itself, as
# the load balancer under infra/ asks /actuator/health/readiness.
ENTRYPOINT ["java", "-Dpdfbox.fontcache=/tmp", "-jar", "application.jar"]
