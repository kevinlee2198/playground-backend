---
name: spring-boot-best-practice
description: Use when building Spring Boot 4.x applications, microservices, or reactive Java applications. Invoke for Spring Data JPA, Spring Security 7, WebFlux, Spring Cloud integration.
---

# Spring Boot Best Practice

Best practices for Spring Boot 4.x development with Spring Framework 7 and Java 21+.

## Core Workflow

1. **Analyze requirements** - Identify service boundaries, APIs, data models, security needs
2. **Design architecture** - Plan microservices/monolith, data access, cloud integration
3. **Implement** - Create services with proper dependency injection and layered architecture
4. **Secure** - Add Spring Security 7, OAuth2, method security, CORS configuration
5. **Test** - Write unit, integration, and slice tests with high coverage
6. **Deploy** - Configure for cloud deployment with health checks and observability

## Reference Guide

Load detailed guidance based on context:

| Topic | Reference | Load When |
|-------|-----------|-----------|
| Web Layer | `references/web.md` | Controllers, REST APIs, validation, exception handling |
| Data Access | `references/data.md` | Spring Data JPA, repositories, transactions, projections |
| Security | `references/security.md` | Spring Security 7, OAuth2, JWT, method security |
| Testing | `references/testing.md` | @SpringBootTest, MockMvc, Testcontainers, test slices |

## Key Principles

- Use Spring Boot 4.x with Java 21+ features
- Apply constructor injection (never field injection with `@Autowired`)
- Use `@RestController` with proper HTTP methods and status codes
- Implement validation with `@Valid` and constraint annotations
- Apply `@Transactional` appropriately for transaction management
- Use `@ConfigurationProperties` for type-safe configuration
- Implement proper exception handling with `@ControllerAdvice`
- Never store secrets in application.properties (use environment variables)
