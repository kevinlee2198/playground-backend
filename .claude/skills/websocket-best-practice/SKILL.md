---
name: websocket-best-practice
description: Use when you add or change a subscription, or code that publishes a live event.
---

# Live events

Mistakes here are silent: a page shows something old, or something the person may no longer see. Decide in this order.

1. **Who sees what.** Check the right when someone subscribes. Then read the state for each person at each event, with fresh permissions. Share a payload only if it is the same for everyone who may listen.
2. **What ends the right.** An open stream notices a lost right only at the next event it reads for that person; a shared payload is not checked. If your change can take the right away, publish an event for it, and end the stream when the read is refused.
3. **When to send.** Publish after the commit, or listeners read the old state. Start listening before the first read, or a change in between is lost.
4. **In what order.** Finish the read for one event before starting the next. Otherwise an older state can arrive last.
5. **Who leaves or falls behind.** Let a running read finish when its viewer leaves; interrupting it can close a pooled database connection. Limit how many events may wait. At the limit, end the stream with an error, so that the client subscribes again; a skipped event goes unnoticed.

Events reach only people connected to the same server instance.

If unsure whether two people may see the same, read for each.

`GameSubscriptionController` is the living example.
