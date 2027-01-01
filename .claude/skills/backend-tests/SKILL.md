---
name: backend-tests
description: Use when you write, change or delete backend tests.
---

# Tests that notice

The usual fault here is a test that stays green on broken code.

1. **See it fail.** Break what the test guards, watch it go red for that reason, undo the break. Enough when every rule you changed has a break that some test catches.
2. **Give a refusal an allowed twin** that differs in one fact. Otherwise the refusal may have another cause. One per reason is enough. If the check follows a lock, also change that fact between the first read and the lock.
3. **Count the database statements of a list** for one entry and for several: the answer is right either way, and only a count that grows with the entries shows a read repeated for each.
4. **Follow a live event as each person:** two who see different things, one who loses access while connected. Make the first read slow. Enough when each gets their state, in order, and nothing after losing access.
5. **Before deleting a test,** name the one that still proves each of its refusals. If none does, keep it.
6. **Say which of two requests is first with `GameRowLockGate.runInQueueOrder`,** not with threads of your own, and hold the row where the app decides between them, whatever row that is. It fails when the second does not wait behind the first. What must be true while both wait goes into its third argument. Name the lock statement there: a request that forgot its lock still waits at the same row with its write, and the answers look right.
