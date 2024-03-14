# playground-backend

# GraphQL
## How to use GraphQL
GraphQL is a way of querying data that allows you to specify the fields in the return object.  
GraphQL tutorial: https://www.apollographql.com/tutorials/

The GraphQL endpoint is `localhost:8080/graphql`.

You can access the interactive graphql sandbox by going to `localhost:8080/graphiql`.

However I would recommend using Postman: https://learning.postman.com/docs/sending-requests/graphql/graphql-overview/

# Managing Gradle Dependencies

## Handling Dependencies
First declare the dependency in the version catalog (`libs.versions.toml` file).
This will centralize the version so it will not differ across multiple modules.
You can then use the dependency with `implementation(libs.name)` in the `build.gradle.kts` file

## Handling BOMs
BOMs (Bill of Materials) are created by organizations that release a lot of SDKs.
For example AWS has different SDKs for S3, Route53, SES, etc. To ensure that the versions of these SDKs is consistent,
they have a BOM that will centralize and manage the SDK versions so there are no conflicts

Declare BOMs in the `playground-config.gradle.kts` file in the `buildSrc` dir.
Unfortunately you cannot use version catalogs in the buildSrc dir.

# How to Create Spring Boot Jar for Production
In development, we run the Spring Boot server by executing the following command:
`./gradlew bootRun`
This is not ideal for production b/c it will download all the dependencies, compile, and then package it into a jar file. This is not ideal, since we want an immediately runnable executable for production. Further, `bootRun` will apply certain development defaults that slow down performance and are not ideal for production.

## Clean the previously built artifacts
First you want to clean any artifacts left over by the old build. To do this run:
`./gradlew clean`

## Generate a Fat Jar
This option is useful if you want to launch an embedded web server. This option will build a fat jar, which includes a tomcat server inside the jar file.  
Run the following commands to generate the fat jar
```bash
cd configuration
../gradlew bootJar
```
This will generate a fat jar in `configuration/build/libs`  
To run it, use
```bash
java -jar ./playground-0.0.1-SNAPSHOT.jar
```
If you want to run it in the background append the '&' symbol
```bash
java -jar ./playground-0.0.1-SNAPSHOT.jar &
```

## Generate a War
This option is useful if you already have a tomcat server. This option will build a war.

# How to run Cerbos
Cerbos is an open core, language-agnostic, scalable authorization solution that makes user permissions and authorization simple to implement and manage by writing context-aware access control policies for application resources.
It is an implementation of an ABAC (Attributed-Based Access Control). It allows the application to check if a user is allowed to perform an action.

See https://docs.cerbos.dev/cerbos/latest/what-is-cerbos

For example, I should not be allowed to modify Amudhan's player even if I am authenticated.

Cerbos runs on a Docker image. To start the Docker image, make sure the server has Docker installed.
Then run this command (assuming you are at the main playground-background dir)
```bash
cd cerbos
docker run --rm --name cerbos -t  -v $(pwd)/policies:/policies -p 3592:3592 -p 3593:3593 ghcr.io/cerbos/cerbos:latest server
```

This will run the latest cerbos image and expose two ports:
- port 3592 exposes http
- port 3593 exposes grpc which is basically a fast version of http
To see some documentation, go to `http://localhost:3592/`

Make sure that the `$(pwd)/policies:/policies` portion points to the policies folder with all the yaml files

# MySQL

## Pull the docker image
```bash
docker pull mysql
```

## Start the docker image
```bash
docker run -p 3306:3306 --name playground-mysql -e MYSQL_ROOT_PASSWORD=password -d mysql
```

## Create the schema in MySQL
First get into the docker image that is running MySQL
```bash
docker exec -it playground-mysql bash
mysql --password
password
```

Then create the DB tables - follow the sql commands in `configuration/src/main/resources/database/mysql-schema.sql`
```mysql-sql
CREATE DATABASE playground;
USE playground;
```

Docker shortcuts
```bash
docker stop playground-mysql
docker start playground-mysql
```
That weird issue with the thingy
https://github.com/docker-library/mysql/issues/230
https://github.com/docker-library/mysql/issues/51
https://github.com/docker-library/mysql/issues/230