---
name: springboot-verification
description: "Verification loop for this Spring Boot 4 Gradle project: build, format (Spotless/Palantir), tests, security scans, and diff review before release or PR."
---

# Spring Boot Verification Loop

Run before PRs, after major changes, and pre-deploy.

## Phase 1: Build

```bash
./gradlew clean assemble -x test
```

If build fails, stop and fix.

## Phase 2: Format (Spotless / Palantir Java Format)

```bash
./gradlew spotlessApply
```

This project auto-runs `spotlessApply` before compilation, but verify manually before PRs.

## Phase 3: Tests

```bash
./gradlew test
```

Report:
- Total tests, passed/failed
- Check for flaky tests or skipped tests

## Phase 4: Security Scan

```bash
# Secrets in source
grep -rn "password\s*=\s*\"\|password:" src/ --include="*.java" --include="*.yaml" --include="*.properties"
grep -rn "sk-\|api_key\|secret" src/ --include="*.java" --include="*.yaml"

# Check for System.out.println (use logger instead)
grep -rn "System\.out\.print" src/main/ --include="*.java"

# Check for raw exception messages in responses
grep -rn "e\.getMessage()" src/main/ --include="*.java"
```

## Phase 5: Diff Review

```bash
git diff --stat
git diff
```

Checklist:
- No debugging logs left (`System.out`, a `log.debug` added only to find a bug)
- Meaningful GraphQL error handling
- Transactions and validation present where needed
- Flyway migrations are correct (V1 file)
- No wildcard imports
- Config changes documented

## Output Template

```
VERIFICATION REPORT
===================
Build:     [PASS/FAIL]
Format:    [PASS/FAIL] (spotlessApply)
Tests:     [PASS/FAIL] (X/Y passed)
Security:  [PASS/FAIL] (findings: N)
Diff:      [X files changed]

Overall:   [READY / NOT READY]

Issues to Fix:
1. ...
2. ...
```
