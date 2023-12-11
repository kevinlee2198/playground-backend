# playground-backend

# How to Create Spring Boot Jar for Production
In development we run the Spring Boot server by executing the following command:
`./gradlew bootRun`
This is not ideal for production b/c it will download all the dependencies, compile, and then package it into a jar file. This is not ideal, since we want an immediately runnable executable for production. Further, `bootRun` will apply certain development defaults that slow down performance and are not ideal for production.

# Clean the previously built artifacts
First you want to clean any artifacts left over by the old build. To do this run:
`./gradlew clean`

# Generate a Fat Jar
This option is useful if you want to launch an embedded web server. This option will build a fat jar, which includes a tomcat server inside the jar file.  
Run the following commands to generate the fat jar
```
cd configuration
../gradlew bootJar
```
This will generate a fat jar in `configuration/build/libs`  
To run it, use
```
java -jar ./playground-0.0.1-SNAPSHOT.jar
```
# Generate a War
This option is useful if you already have a tomcat server. This option will build a war.