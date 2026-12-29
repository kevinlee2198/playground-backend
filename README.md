# Playground

A Java 21 Spring Boot application serving a GraphQL API, secured by Keycloak.

## Prerequisites

* **Java 21**
* **Docker** (for containerization)
* **Keycloak** (Identity Provider, provided in docker compose)

## Quick Start (Local Dev)

1. **Run the app**
    ```bash
    ./gradlew bootRun --args='--spring.profiles.active=local'
    ```
    Due to the `org.springframework.boot:spring-boot-docker-compose` dependency this will trigger docker to spin up the deps
2. **Configure a Keycloak Realm**
    Go to http://localhost:8081 and sign in with admin, admin
    Then follow https://wjw465150.gitbooks.io/keycloak-documentation/content/server_admin/topics/realms/create.html or use chatgpt to walk you through
    You can name the realm `playground-local`
3. **Configure a Client**
    Create a client for that realm. Use the following options:
    Client type: OpenID Connect (OIDC)
    Client ID: `playground-web-client`
    Client Authentication: Off
    Authentication flow: Standard flow, Direct Access Grants
    Root URL: http://localhost:3000
4. **Create a User In Keycloak**
    Follow https://wjw465150.gitbooks.io/keycloak-documentation/content/server_admin/topics/users/create-user.html
    Username: testuser
    Password: password (set as not temporary)
    Fill out the email and first/last names as well
5. **Update issuer-uri**:
    In application-dev.yaml update the issuer-uri to be http://localhost:8081/realms/my-realm
    This will allow the server to know how to decode the JWT bearer token
6. **Re-Run the App**:
    ```bash
    export PLAYGROUND_ICAL_FEEDHMACKEYS_V1="$(openssl rand -base64 48)"  # iCal feed HMAC key (≥ 32 bytes); the dev profile has no committed key
    export PLAYGROUND_HIDDENUSER_HANDLEHMACKEY="$(openssl rand -base64 48)"  # hidden-user handle HMAC key (≥ 32 bytes); the dev profile has no committed key
    export PLAYGROUND_SECURITY_CLIENT_ID="playground-web-client"  # the Client ID from step 3; the dev and prod profiles do not start without it
    export PLAYGROUND_MAPSEARCH_APIKEY="..."  # optional: a Geoapify API key; without it nobody can search the map, and a place picked on it does not become a venue
    export PLAYGROUND_SIGNINSERVER_CLIENTSECRET="..."  # optional: the secret of the Keycloak client `playground-server`, see "Let the server remove accounts"; without it a deleted account stays at Keycloak
    ./gradlew bootRun --args='--spring.profiles.active=dev'
    ```
   Due to the `org.springframework.boot:spring-boot-docker-compose` dependency this will trigger docker to spin up the deps
7. **Get a JWT from the local Keycloak Server**
    ```bash
    curl --location 'http://localhost:8081/realms/{my-realm}/protocol/openid-connect/token' \
    --header 'Content-Type: application/x-www-form-urlencoded' \
    --data-urlencode 'client_id={my-client-id}' \
    --data-urlencode 'username={user}' \
    --data-urlencode 'password={passowrd}' \
    --data-urlencode 'grant_type=password' \
    --data-urlencode 'client_secret={my-secret}'
    ```

Note that the DB will change. You will need to run `docker compose -f compose-local.yaml rm -sf postgres && docker volume rm playground-backend_playground_server_postgres_data` before running the server to reset the data

## API Endpoints
### GraphQL
The application uses Spring for GraphQL.
- Endpoint: http://localhost:8080/graphql
- Method: POST

### GraphiQL (Explorer)
If enabled in the dev profile, you can access the interactive explorer here:
- URL: `http://localhost:8080/graphiql`

Note: You may need to inject a valid Bearer Token in the headers section of GraphiQL to interact with secured queries:

```JSON
{
"Authorization": "Bearer <YOUR_ACCESS_TOKEN>"
}
```

Postman comes with a graphql schema inspector and is very nice

## Gradle Commands
Using the included Gradle Wrapper (./gradlew):
|Action|Command|Description|
|Run Locally|`./gradlew bootRun --args='--spring.profiles.active=local'`|Runs the app with the local profile. The default profile does not boot: `playground.api-base-url` and the iCal HMAC keyring have no defaults.|
|Build JAR|`./gradlew bootJar`|Creates an executable JAR in build/libs.|
|Run Tests|`./gradlew test`|Runs unit and integration tests.|
|Clean|`./gradlew clean`|Removes the build directory.|

## Docker
The project uses a multi-stage Docker build optimized for production (Alpine Linux + Java 21). 

If you want to Build the Image
   ```bash
   docker build -t playground-api-server .
   ```

## Access the services
- Playground server: `localhost:8080/graphql`
- Keycloak server: `localhost:8081`
  - user: admin
  - password: admin
- App Database: localhost:5432
  - User: myuser
  - Pass: secret
- Cerbos: localhost:3592

## Send docker image to AWS
We are hosted on AWS. Follow these steps to verify store the docker image onto AWS to deploy

### Find the registry
Before you can push layers, you need a "bucket" (Repository) in AWS ECR to hold them.
This repo has been provisioned using CDK in the playground-infra bucket.
Find the repositoryUri for the `playground-backend`

### Build, Tag, and Push
This is the standard workflow you will run whenever you change your code.
1. Login Docker to AWS. Docker needs permission to upload to your AWS account. This command gets a temporary password from AWS and gives it to Docker.
    ```bash
   aws ecr get-login-password --region us-west-1 | docker login --username AWS --password-stdin 123456789012.dkr.ecr.us-west-1.amazonaws.com
    ```
2. Build the Image
    ```bash
   docker build -t playground-api-server .
    ```
3. Tag the Image. Format: `docker tag <local-name> <ecr-uri>:latest`
   ```bash
    docker tag playground-api-server:latest 123456789012.dkr.ecr.us-west-1.amazonaws.com/playground-api-server:latest 
   ```
4. Push the Layers
   ```bash
   docker push 123456789012.dkr.ecr.us-west-1.amazonaws.com/playground-api-server:latest
   ```

## Profiles
The local profile will run everything locally
The dev profile will use an external keycloak server. It will allow you to connect to the dev db.
The prod profile is only used for deployment

## Data from others

`src/main/resources/db/migration/R__time_zone_area.sql`, the map of time zones, contains information from
[timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder), made from OpenStreetMap data,
© [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). That file is available under the
[Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/).

The places a search finds on the map, and the names, addresses and points of venues picked there, come from
[Geoapify](https://www.geoapify.com) and OpenStreetMap, and so do the recorded answers in
`src/test/resources/map-search`.

## Keycloak
### Enable User Registration
Realm Settings -> Login -> Enable User Registration

### Let the server remove accounts
Create a second client in the realm:
- Client ID: `playground-server`
- Client Authentication: On
- Authentication flow: only Service accounts roles
- Service accounts roles -> Assign role: only `manage-users` of `realm-management`
- Client scopes -> Add client scope: `kc-admin-api`, as Default; without it Keycloak refuses the client's tokens

Its secret is under Credentials. `e2e/e2e-realm.json` holds the same client.

## Claude

### Plugins
Recommended global plugins:
- claude-code-setup
- claude-md-management
- code-review
- context7
- feature-dev
- github
- jdtls-lsp
- pr-review-toolkit
- security-guidance
- skill-creator
- superpowers
- typescript-lsp

### Skills
Copy and paste skills from:
- https://github.com/obra/superpowers
- https://github.com/anthropics/skills/tree/main/skills
- https://github.com/VoltAgent/voltagent
- https://github.com/OthmanAdi/planning-with-files
- https://github.com/affaan-m/everything-claude-code