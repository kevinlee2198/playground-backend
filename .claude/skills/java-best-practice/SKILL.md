---
name: java-best-practice
description: Use when building enterprise Java applications with Spring Boot 4.x, Spring Framework 7, microservices, or reactive programming. Invoke for WebFlux, JPA optimization, Spring Security 7, cloud-native patterns, JUnit 6 testing.
---

# Java Best Practice

Best practices for enterprise Java development with Spring Boot 4.x and Java 21.

## Core Workflow

1. **Architecture analysis** - Review project structure, dependencies, Spring config
2. **Domain design** - Create models following DDD and Clean Architecture
3. **Implementation** - Build services with Spring Boot best practices
4. **Data layer** - Optimize JPA queries, implement repositories
5. **Testing** - Write tests with JUnit 6, TestContainers, target 85%+ coverage

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Spring Boot | `references/spring-boot-setup.md` | Project setup, configuration, starters |
| Reactive | `references/reactive-webflux.md` | WebFlux, Project Reactor, R2DBC |
| Data Access | `references/jpa-optimization.md` | JPA, Hibernate, query tuning |
| Security | `references/spring-security.md` | OAuth2, JWT, method security |
| Testing | `references/testing-patterns.md` | JUnit 6, TestContainers, Mockito |

## Key Principles

- Use Java 21 features (records, sealed classes, pattern matching)
- Apply Clean Architecture and SOLID principles
- Use constructor injection, not field injection
- Always validate inputs and handle exceptions properly
- Use `@Transactional` appropriately for transaction boundaries
- Prefer Spring Data repositories over manual EntityManager usage
- Document APIs with OpenAPI/Swagger
- Apply database migrations with Flyway/Liquibase
