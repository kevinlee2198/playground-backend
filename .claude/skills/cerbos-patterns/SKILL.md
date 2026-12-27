---
name: cerbos-patterns
description: Use when you change a file in `cerbos/policies`, or who may see or do something.
---

# Who may see or do what

A mistake here rarely points back to the policy: a list fails, a right is missing, or somebody can do too much. Decide in this order.

1. **Who the rule lets in.** `roles` and `derivedRoles` in one rule mean either, not both. With `user` in `roles`, every signed-in person passes.
2. **Where else the rule is read.** Some lists turn the policy's `read` rule into a query; others repeat it by hand in their own, and do not follow your change. In the first kind, an attribute of the thing that you add to the rule needs a translation in every query that uses the rule, or the read fails. A check of one thing has to send its value too, or it normally refuses. Enough when you have followed every list that returns this kind of thing.
3. **When to ask.** Take the lock first, then read what the decision rests on, then ask. A status read before the lock may be old.
4. **How to prove it.** The policies have tests of their own, which Gradle does not run. The policy step of the GitHub workflow has the command.

`GameVisibilityAttributeMaps` is the living example of a translation.
