# Cerbos Policy Reference

## Resource Policies

Define authorization rules for actions on resources.

```yaml
apiVersion: api.cerbos.dev/v1
resourcePolicy:
  resource: "album:object"       # Resource kind identifier
  version: "default"             # Policy version ("default" is fallback)
  scope: "acme.corp"             # Optional organizational scope
  importDerivedRoles:
    - common_roles               # References derived role definition names
  constants:
    import: [common_constants]
    local:
      max_age_days: 30
  variables:
    import: [common_variables]
    local:
      is_owner: request.resource.attr.owner_id == request.principal.id
  rules:
    - actions: ["read"]
      effect: EFFECT_ALLOW
      roles: ["user", "anonymous"]

    - actions: ["update", "delete"]
      effect: EFFECT_ALLOW
      derivedRoles: [owner]

    - actions: ["*"]
      effect: EFFECT_ALLOW
      roles: [admin]
  schemas:
    principalSchema:
      ref: cerbos:///principal.json
    resourceSchema:
      ref: cerbos:///album/object.json
```

### Rule Fields

| Field | Description |
|-------|-------------|
| `actions` | Action names; supports wildcard patterns (`:` delimited, e.g., `a:*:d`) |
| `effect` | `EFFECT_ALLOW` or `EFFECT_DENY` (DENY takes precedence over ALLOW) |
| `roles` | Static roles the rule applies to; `*` matches any role |
| `derivedRoles` | Computed roles from derived role definitions |
| `condition` | Optional CEL expression gating the rule |
| `name` | Optional rule identifier |
| `output` | Optional expressions evaluated on rule activation |

### CRITICAL: `roles` + `derivedRoles` Semantics

When a rule specifies BOTH `roles` and `derivedRoles`, they are **ORed** — the rule matches if the principal has ANY listed role OR ANY listed derived role. This means:

```yaml
# BUG: Any authenticated user matches because they have the "user" role
- actions: ["update"]
  effect: EFFECT_ALLOW
  roles: ["user"]           # <-- This makes derivedRoles redundant!
  derivedRoles: [owner]
```

```yaml
# CORRECT: Only principals matching the "owner" derived role can update
- actions: ["update"]
  effect: EFFECT_ALLOW
  derivedRoles: [owner]     # parentRoles on the derived role ensures authentication
```

Only use `roles` alone (for broad access) or `derivedRoles` alone (for conditional access). Never combine them in the same rule unless you intend OR semantics.

---

## Derived Roles

Augment static RBAC roles with runtime context.

```yaml
apiVersion: "api.cerbos.dev/v1"
derivedRoles:
  name: common_roles
  constants:
    local:
      admin_group: "platform-admins"
  variables:
    local:
      is_admin: request.principal.attr.group == constants.admin_group
  definitions:
    - name: owner
      parentRoles: ["user"]
      condition:
        match:
          expr: request.resource.attr.owner_id == request.principal.id

    - name: team_member
      parentRoles: ["user"]
      condition:
        match:
          expr: request.principal.id in request.resource.attr.team_member_ids

    - name: org_admin
      parentRoles: ["user"]
      condition:
        match:
          expr: variables.is_admin
```

### Key Rules

- `parentRoles`: Static roles required for the derived role to activate. Use `["*"]` for any role.
- `condition`: CEL expression that must evaluate to `true` for the role to be granted.
- A principal can match multiple derived roles simultaneously.
- Derived role names must NOT be used as `roles` in API requests — Cerbos determines them automatically at runtime.
- Local variables in derived roles cannot be referenced in resource policies that import them.

---

## Principal Policies

Define permission overrides for specific users.

```yaml
apiVersion: api.cerbos.dev/v1
principalPolicy:
  principal: "daffy_duck"
  version: "default"
  rules:
    - resource: "leave_request"
      actions:
        - action: "approve"
          effect: EFFECT_DENY
          condition:
            match:
              expr: request.resource.attr.status == "PENDING"
```

Use sparingly — for individual exceptions, not general authorization patterns.

---

## Exported Variables

Reusable variable definitions shared across policies.

```yaml
apiVersion: api.cerbos.dev/v1
exportVariables:
  name: common_variables
  definitions:
    is_active: request.resource.attr.status == "ACTIVE"
    is_owner: request.resource.attr.owner_id == request.principal.id
```

Import in policies:

```yaml
variables:
  import: [common_variables]
```

Reference: `variables.is_active` or `V.is_active`

---

## Exported Constants

Reusable literal values (YAML/JSON syntax, not CEL).

```yaml
apiVersion: api.cerbos.dev/v1
exportConstants:
  name: common_constants
  definitions:
    max_retries: 3
    allowed_statuses: ["ACTIVE", "PENDING"]
```

Reference: `constants.max_retries` or `C.max_retries`

---

## Scoped Policies

Hierarchical policy overrides using dot-separated scopes (e.g., `org.dept.team`).

Evaluation traverses most-specific to least-specific:
1. `org.dept.team` → 2. `org.dept` → 3. `org` → 4. base (no scope)

**No gaps allowed** in the policy chain.

Two modes:
- `SCOPE_PERMISSIONS_OVERRIDE_PARENT`: First policy to produce a decision wins.
- `SCOPE_PERMISSIONS_REQUIRE_PARENTAL_CONSENT_FOR_ALLOWS`: Child policies can only restrict, not expand access.
