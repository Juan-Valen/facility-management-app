# WeClean API server (part 13). Build:
#   docker build -t weclean-server server/
# or use docker-compose.yml (server + Postgres). Configuration is by environment variables only
# (see server/README.md); no secrets are baked into the image.
FROM golang:1.25-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . ./
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/weclean-server .

# Distroless: no shell, runs as an unprivileged user.
FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/weclean-server /weclean-server
ENV PORT=8080
EXPOSE 8080
USER nonroot:nonroot
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 CMD ["/weclean-server", "-healthcheck"]
ENTRYPOINT ["/weclean-server"]
