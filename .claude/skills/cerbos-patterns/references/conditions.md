# Cerbos Conditions & CEL Reference

## Condition Structure

### Single Expression

```yaml
condition:
  match:
    expr: request.resource.attr.status == "PENDING"
```

### Logical Operators

```yaml
# AND — all must be true
condition:
  match:
    all:
      of:
        - expr: R.attr.status == "DRAFT"
        - expr: R.attr.department == P.attr.department

# OR — at least one must be true
condition:
  match:
    any:
      of:
        - expr: R.attr.owner_id == P.id
        - expr: P.id in R.attr.editor_ids

# NOT — none can be true
condition:
  match:
    none:
      of:
        - expr: R.attr.archived == true
```

### Nested Composition

```yaml
condition:
  match:
    all:
      of:
        - expr: R.attr.status == "DRAFT"
        - any:
            of:
              - expr: R.attr.dev == true
              - expr: R.attr.id.matches("^[98][0-9]+")
        - none:
            of:
              - expr: R.attr.qa == true
```

---

## Top-Level Identifiers

| Identifier | Alias | Description |
|-----------|-------|-------------|
| `request.principal` | `P` | Current principal |
| `request.resource` | `R` | Current resource |
| `request.principal.id` | `P.id` | Principal ID |
| `request.principal.roles` | `P.roles` | Principal roles |
| `request.principal.attr` | `P.attr` | Principal attributes |
| `request.resource.id` | `R.id` | Resource ID |
| `request.resource.attr` | `R.attr` | Resource attributes |
| `request.auxData` | - | JWT claims and external context |
| `variables` | `V` | Policy-defined variables |
| `constants` | `C` | Policy-defined constants |
| `globals` | `G` | Engine-level globals |
| `runtime.effectiveDerivedRoles` | - | Computed derived roles (resource policies only) |

---

## Operators

**Comparison:** `==`, `!=`, `<`, `<=`, `>`, `>=`
**Logical:** `&&`, `||`, `!`
**Membership:** `in` (list/map membership)
**Ternary:** `condition ? true_val : false_val`
**Arithmetic:** `+`, `-`, `*`, `/`, `%`

---

## Common Functions

### Strings

```cel
"hello".contains("ell")              // true
"hello".startsWith("hel")            // true
"hello".endsWith("llo")              // true
"a,b,c".split(",")                   // ["a", "b", "c"]
"hello".matches("^h.*o$")            // true (RE2 regex)
"hello".upperAscii()                 // "HELLO"
```

### Collections

```cel
[1, 2, 3].size()                     // 3
[1, 2, 3].filter(x, x > 1)          // [2, 3]
[1, 2, 3].map(x, x * 2)             // [2, 4, 6]
[1, 2, 3].all(x, x > 0)             // true
[1, 2, 3].exists(x, x == 2)         // true

// Cerbos-specific set operations
intersect([1, 2, 3], [2, 3, 4])      // [2, 3]
[1, 2, 3].except([2])               // [1, 3]
hasIntersection([1, 2], [2, 3])      // true
```

### Timestamps & Durations

```cel
timestamp("2023-01-01T00:00:00Z")    // parse RFC3339
now()                                 // current server time
timestamp(R.attr.created_at).timeSince() > duration("24h")
timestamp(R.attr.expires).getFullYear()
```

### IP Addresses

```cel
P.attr.ip_address.inIPAddrRange("10.0.0.0/8")
```

### Hierarchies (Cerbos-specific)

```cel
hierarchy("a.b.c").ancestorOf(hierarchy("a.b.c.d"))    // true
hierarchy("a.b.c").descendentOf(hierarchy("a.b"))       // true
hierarchy("a.b.c").siblingOf(hierarchy("a.b.d"))        // true
```

---

## YAML Quoting Tips

CEL expressions containing quotes need YAML handling:

```yaml
# Block scalar (preferred for complex expressions)
condition:
  match:
    expr: >
      ("admin" in P.roles) && R.attr.status == "ACTIVE"

# Parentheses to avoid YAML conflicts
condition:
  match:
    expr: ("admin" in P.roles)
```

Use `cerbos repl` to test expressions interactively.
