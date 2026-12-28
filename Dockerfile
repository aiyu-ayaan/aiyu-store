# The store: catalog, app files and website in one server.
#   docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build

# The website is the same for every processor, so it is built on the machine's own.
FROM --platform=$BUILDPLATFORM node:26-slim AS web
WORKDIR /src
RUN npm install -g pnpm@12
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY web/package.json web/
COPY desktop/package.json desktop/
RUN --mount=type=cache,target=/root/.local/share/pnpm/store pnpm install --frozen-lockfile --filter @aiyu-store/web
COPY web web
RUN pnpm --filter @aiyu-store/web build

FROM rust:1-bookworm AS server
WORKDIR /src
COPY server .
RUN --mount=type=cache,target=/usr/local/cargo/registry --mount=type=cache,target=/src/target \
    # COPY keeps old dates, and cargo would then use the cached build.
    find src migrations -type f -exec touch {} + && \
    cargo build --release --locked && cp target/release/aiyu-store-server /aiyu-store-server && mkdir /data

# No shell and no package manager.
FROM gcr.io/distroless/cc-debian12
COPY --from=server /aiyu-store-server /usr/local/bin/aiyu-store-server
COPY --from=web /src/web/dist /web
# A new volume takes the owner of this folder.
COPY --from=server --chown=1000:1000 /data /data
USER 1000:1000
ENV STORE_LISTEN=0.0.0.0:8090 STORE_DATA_DIR=/data STORE_WEB_DIR=/web
VOLUME /data
EXPOSE 8090
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --start-interval=1s CMD ["aiyu-store-server", "healthcheck"]
ENTRYPOINT ["aiyu-store-server"]
