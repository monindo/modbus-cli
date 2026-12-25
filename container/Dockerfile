# The modbus command in a container, to run `modbus serve` as a service. container/build.sh builds it from this
# checkout. The build needs only this file and modbus.jar, the self-contained jar of a release.
FROM eclipse-temurin:21-jre-jammy@sha256:c49679030e6d840bd2ec87f6f0fe4bef44f788db4b80128c2b09f71563aa1a7f
COPY modbus.jar /opt/modbus/modbus.jar
RUN chmod 0644 /opt/modbus/modbus.jar \
    && printf '#!/bin/sh\nexec java -jar /opt/modbus/modbus.jar "$@"\n' > /usr/local/bin/modbus \
    && chmod 0755 /usr/local/bin/modbus \
    && useradd --system --uid 10001 --user-group --create-home --home-dir /home/modbus --shell /usr/sbin/nologin modbus \
    && mkdir -p /etc/modbus /var/lib/modbus \
    && chown 10001:10001 /var/lib/modbus
ENV MODBUS_CONFIG_DIR=/etc/modbus MODBUS_STATE_DIR=/var/lib/modbus
USER 10001:10001
WORKDIR /home/modbus
EXPOSE 1502/tcp
ENTRYPOINT ["modbus"]
CMD ["serve", "/etc/modbus/serve.yaml", "--listen", "0.0.0.0:1502", "--allow-from", "10.0.0.0/8", \
     "--allow-from", "172.16.0.0/12", "--allow-from", "192.168.0.0/16"]
ARG VERSION=dev
ARG REVISION=unknown
ARG CREATED=1970-01-01T00:00:00Z
LABEL org.opencontainers.image.title="modbus-cli" \
      org.opencontainers.image.description="The modbus command: publish values as a Modbus server, read and write devices" \
      org.opencontainers.image.vendor="Monindo" \
      org.opencontainers.image.licenses="AGPL-3.0-only" \
      org.opencontainers.image.source="https://github.com/monindo/modbus-cli" \
      org.opencontainers.image.version="$VERSION" \
      org.opencontainers.image.revision="$REVISION" \
      org.opencontainers.image.created="$CREATED" \
      org.opencontainers.image.base.name="docker.io/library/eclipse-temurin:21-jre-jammy"
