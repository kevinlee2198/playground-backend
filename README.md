# Playground

A Java 21 Spring Boot application serving a GraphQL API, secured by Keycloak.

## Prerequisites

* **Java 21**
* **Docker** (for containerization)
* **Keycloak** (Identity Provider, provided in docker compose)

## Quick Start (Local Dev)

1. **Start Keycloak** (Ensure your local Keycloak is running on port 8081 or similar to avoid conflict).
2. **Configure Environment**:
   Set the following environment variables (or update `application.yml`):
   ```bash
   export SPRING_PROFILES_ACTIVE=dev
   export KEYCLOAK_ISSUER_URI=http://localhost:8081/realms/my-realm
   ```
3. **Run the App**:
   ```bash
   ./gradlew bootRun
   ```
   Due to the `org.springframework.boot:spring-boot-docker-compose` dependency this will trigger docker to spin up the deps

To get a JWT from the local keycloak server run
```bash
curl --location 'http://localhost:8081/realms/{my-realm}/protocol/openid-connect/token' \
--header 'Content-Type: application/x-www-form-urlencoded' \
--data-urlencode 'client_id={my-client-id}' \
--data-urlencode 'username={user}' \
--data-urlencode 'password={passowrd}' \
--data-urlencode 'grant_type=password' \
--data-urlencode 'client_secret={my-secret}'
```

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

## Gradle Commands
Using the included Gradle Wrapper (./gradlew):
|Action|Command|Description|
|Run Locally|`./gradlew bootRun`|Runs the app with the default profile.|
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