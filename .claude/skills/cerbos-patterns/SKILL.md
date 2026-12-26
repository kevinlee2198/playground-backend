---
name: cerbos-patterns
description: >
  Cerbos authorization engine patterns: resource policies, derived roles, conditions (CEL),
  PlanResources query filtering, and best practices. Use when writing or reviewing Cerbos
  policy YAML files, designing authorization rules, implementing Cerbos integration in
  application code, choosing between CheckResources vs PlanResources, writing CEL condition
  expressions, or debugging authorization decisions.
---

# Cerbos Authorization Patterns

## Quick Reference

- **Policy syntax, derived roles, variables, scoped policies**: See [references/policies.md](references/policies.md)
- **CEL conditions, operators, functions**: See [references/conditions.md](references/conditions.md)
- **PlanResources for read filtering**: See [references/plan-resources.md](references/plan-resources.md)

## Policy Design Patterns

### Action-Led (Recommended Default)

Organize rules by action, list which roles can perform each. Best when roles overlap.

```yaml
rules:
  - actions: [read]
    effect: EFFECT_ALLOW
    roles: [user, anonymous]
  - actions: [create, update]
    effect: EFFECT_ALLOW
    derivedRoles: [owner, editor]
  - actions: [delete]
    effect: EFFECT_ALLOW
    derivedRoles: [owner]
```

### Role-Led

Organize by role when roles are distinct with minimal action overlap.

```yaml
rules:
  - actions: [read, create, update, delete, approve]
    effect: EFFECT_ALLOW
    roles: [admin]
  - actions: [read, create]
    effect: EFFECT_ALLOW
    roles: [user]
```

### Blanket Allow + Granular Deny

Grant everything, explicitly deny exceptions. Use when a role can do almost everything.

```yaml
rules:
  - actions: ["*"]
    effect: EFFECT_ALLOW
    roles: [senior_manager]
  - actions: [fire_employee]
    effect: EFFECT_DENY
    roles: [senior_manager]
    condition:
      match:
        expr: R.attr.department != P.attr.department
```

DENY always takes precedence over ALLOW when multiple rules match.

## Critical Pitfall: `roles` + `derivedRoles` in Same Rule

These are **ORed**, not ANDed. A rule with `roles: [user]` and `derivedRoles: [owner]` matches ANY authenticated user — the derived role is redundant. Use only `derivedRoles` when access should be conditional. See [references/policies.md](references/policies.md) for details.

## Write vs Read Authorization

| Operation | Use | Why |
|-----------|-----|-----|
| Single-resource mutation | `CheckResources` | Load entity, build attributes, check once |
| List/paginated query | `PlanResources` | Push authorization into DB query as WHERE clause |

For writes: gather all context attributes, pass to Cerbos, get a yes/no answer.
For reads: get conditions from Cerbos, translate to SQL/JPA predicates, fetch only authorized rows.

See [references/plan-resources.md](references/plan-resources.md) for PlanResources adapter implementation.

## Multi-Tenancy

Prefer **static policies with dynamic context** over generating policies per tenant:

1. Define policies once with condition expressions
2. Pass tenant context as principal attributes at runtime
3. Use nested attribute maps keyed by resource/tenant ID

Only use the Admin API for dynamic policies when tenants self-manage authorization rules.

## Repository Structure

```
cerbos/policies/
  derived_roles_game.yaml     # one per area: chat, common, game, league
  stat_entry_variables.yaml   # variables shared by the *_stats.yaml policies
  resource_name.yaml
  resource_name_test.yaml
```

- The folder is flat, with no principal policies and no `_schemas/`
- Policy files must be the only YAML/JSON at root (other files invalidate the repo)
- `_schemas/`, if added, must be top-level
- Test files: suffix `_test`, extensions `.yaml`/`.yml`/`.json`
- `testdata/` directories and hidden files are ignored
