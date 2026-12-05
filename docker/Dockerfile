FROM debian:bookworm-slim
RUN apt-get update \
 && apt-get install -y --no-install-recommends gnucobol3 python3 faketime \
 && rm -rf /var/lib/apt/lists/*
ENV TZ=UTC
WORKDIR /work
