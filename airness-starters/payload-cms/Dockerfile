# The standalone server is built on the host by `mvn clean verify` and only copied here: a build stage inside the
# image would install the packages again from a registry, and run the build without the harness that verified it.
# `next.config.ts` enables the standalone output, which carries the server, the dependencies it was traced to
# need and the public files; the static client assets are copied beside it.
#
# Pinned by digest so an upstream rebuild of the tag cannot change what is built here; resolve a new digest with
# `docker buildx imagetools inspect gcr.io/distroless/nodejs26-debian13:nonroot` when bumping.
#
# A distroless image holds Node and the libraries it needs, without a shell, a package manager or npm. So few packages
# leave little for a vulnerability to be found in, and the image is rebuilt soon after Debian fixes one.
FROM gcr.io/distroless/nodejs26-debian13:nonroot@sha256:1999add58ac3e8267655ac284abb7a518edd4bc39c2d41fa77beb50844421661
WORKDIR /application
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
COPY --chown=10001:10001 .next/standalone/ ./
COPY --chown=10001:10001 .next/static/ ./.next/static/
# The certificate authorities of Amazon RDS, against which the server verifies the database it connects to.
COPY certs/rds-global-bundle.pem /application/certs/rds-global-bundle.pem
USER 10001:10001
EXPOSE 3000
# The health endpoint answers 200 only while the database does, so a server that lost it is marked unhealthy. Node asks
# it, since the image holds no other HTTP client.
HEALTHCHECK --interval=30s --timeout=5s --retries=3 CMD ["/nodejs/bin/node", "--eval", "fetch('http://127.0.0.1:3000/api/health').then((answer) => process.exit(answer.ok ? 0 : 1))"]
# The container reads its configuration when it starts, and applies the pending migrations before it serves;
# AGENTS.md, section Deployment, describes it.
CMD ["server.js"]
