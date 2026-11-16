# Postgres SQL
## Requirements
* Install docker.

## run Postgres on docker container
Start Postgres by running the following command in the parent folder of database.

```bash
docker run --name facilities-psql \
-e POSTGRES_PASSWORD=mysecretpassword \
-v $(pwd)/database/init.sql:/docker-entrypoint-initdb.d/init.sql \
-p 5432:5432 -d postgres:18-alpine
```

You can terminate the container by pressing ctrl-C


Note on windows you have to give absolute path to the config-directory. 
For example:

```bash
docker run --name facilities-psql \
-e POSTGRES_PASSWORD=mysecretpassword \
-v C:\..\path-to-carcassonne\..\database\init.sql:/docker-entrypoint-initdb.d/init.sql \
-p 5432:5432 -d postgres:18-alpine
```

You can also make a batch file:
```bash
docker run --name carcassonne-psql \
-e POSTGRES_PASSWORD=mysecretpassword \
-v %cd%\database\init.sql:/docker-entrypoint-initdb.d/init.sql \
-p 5432:5432 -d postgres:18-alpine
```




## Interact with database within the container
To run your own sql queries, you can use the following command.

```bash
docker exec -it facilities-psql psql -U postgres
```

## Working PowerShell command
For running locally on windows, the following command should work in PowerShell:
```powershell
   docker run --name facilities-psql
   -e POSTGRES_PASSWORD=mysecretpassword
   -v C:\Users\Omistaja\IdeaProjects\facility-management-app\database\init.sql:/docker-entrypoint-initdb.d/init.sql
   -p 5432:5432 -d postgres:18-alpine
```
