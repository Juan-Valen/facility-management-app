# Postgres with the WeClean schema baked in (part 13). docker-compose.yml builds this, so the stack also
# works where bind mounts don't (remote Docker hosts, Colima with the repo outside $HOME).
# database/init.sql runs once, on an empty data volume.
FROM postgres:16
COPY init.sql /docker-entrypoint-initdb.d/01-init.sql
