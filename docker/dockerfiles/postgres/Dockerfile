FROM ubuntu:26.04

# Harden apt against transient Ubuntu-mirror hiccups (mirror sync in progress,
# flaky DNS, stale CDN edges). Retry a few times, bump the read timeout, and
# disable HTTP caching so a stale index doesn't get re-served.
RUN printf 'Acquire::Retries "5";\nAcquire::http::Timeout "30";\nAcquire::https::Timeout "30";\nAcquire::http::No-Cache "true";\n' \
        > /etc/apt/apt.conf.d/99-retries

RUN apt update && apt install -y \
  build-essential \
  libreadline-dev \
  zlib1g-dev \
  flex \
  bison \
  wget \
  git \
  ca-certificates \
  sudo \
  locales \
  libicu-dev \
  pkg-config \
  curl \
  && sed -i '/en_US.UTF-8/s/^# //g' /etc/locale.gen \
  && locale-gen \
  && update-locale LANG=en_US.UTF-8 \
  && apt clean

# Source tag for the PostgreSQL git checkout (PostgreSQL 18.7). The data directory stays at
# /var/lib/postgresql/data, so an existing PostgreSQL 18 data directory starts unchanged.
ENV PG_VERSION_TAG=REL_18_7
ENV PG_DATA="/var/lib/postgresql/data"
ENV PG_BIN="/usr/local/pgsql/bin"
ENV PATH="$PG_BIN:$PATH"

WORKDIR /usr/src

RUN git clone --branch $PG_VERSION_TAG https://github.com/postgres/postgres.git \
  && cd postgres \
  && ./configure --prefix=/usr/local/pgsql \
  && make -j$(nproc) \
  && make install

# pg_repack: rebuilds a bloated table online (as VACUUM FULL does, but with only brief exclusive locks), e.g. after
# the first spent-UTxO pruning catch-up. Built against the PostgreSQL above with PGXS; enable it per database with
# CREATE EXTENSION pg_repack and run the pg_repack client of the same version (installed in $PG_BIN).
ENV PG_REPACK_VERSION=1.5.3
RUN git clone --branch ver_$PG_REPACK_VERSION --depth 1 https://github.com/reorg/pg_repack.git \
  && cd pg_repack \
  && make PG_CONFIG=$PG_BIN/pg_config \
  && make PG_CONFIG=$PG_BIN/pg_config install

RUN useradd -m -U -s /bin/bash postgres

RUN mkdir -p "$PG_DATA"

VOLUME ["$PG_DATA"]

COPY ./docker/dockerfiles/postgres/entrypoint.sh /sbin/entrypoint.sh
RUN chmod +x /sbin/entrypoint.sh

WORKDIR /

ENTRYPOINT ["/sbin/entrypoint.sh"]

