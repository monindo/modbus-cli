# The modbus command in a container, to run `modbus serve` as a service. Put modbus.jar (the self-contained jar of a
# release) next to this file, then: docker build -t modbus-serve .
FROM eclipse-temurin:21-jre-noble
COPY modbus.jar /opt/modbus/modbus.jar
RUN printf '#!/bin/sh\nexec java -jar /opt/modbus/modbus.jar "$@"\n' > /usr/local/bin/modbus \
    && chmod 0755 /usr/local/bin/modbus \
    && useradd --system --uid 10001 --create-home --home-dir /home/modbus --shell /usr/sbin/nologin modbus \
    && mkdir -p /etc/modbus /var/lib/modbus \
    && chown 10001:10001 /var/lib/modbus
ENV MODBUS_CONFIG_DIR=/etc/modbus MODBUS_STATE_DIR=/var/lib/modbus
USER 10001:10001
WORKDIR /home/modbus
EXPOSE 1502/tcp
ENTRYPOINT ["modbus"]
CMD ["serve", "/etc/modbus/serve.yaml", "--listen", "0.0.0.0:1502", "--allow-from", "10.0.0.0/8", \
     "--allow-from", "172.16.0.0/12", "--allow-from", "192.168.0.0/16"]
