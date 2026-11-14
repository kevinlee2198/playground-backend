# Archived leagues, groups and organizations: product recommendations (A2)

**Author:** Product · **Date:** 2026-11-12 · **Status:** Recommendations for the product owner to accept or override

## Summary

Archiving is how an admin says "this is finished, keep it as a record". Today only the entity's own settings honour that. Almost everything around it still works: people can join through old invite links, admins can reshuffle roles, captains can report and confirm results, and admins can schedule new seasons. The recommendations below follow one rule: **an archived league, group or organization can shrink but never grow or change.** People can leave or be removed, and an admin can still take down a logo. Nothing can be added, edited or played. Archiving also **closes the books**. Anything still in progress is settled at the moment of archive, and the archive screen shows the admin what that will be. Archive stays permanent. No unarchive is planned, but these recommendations would still hold if one is added later. The one thing that should exist before real users arrive is a way for a platform operator to remove abusive content from an archived page.

| # | Decision | Recommendation | Confidence |
|---|---|---|---|
| 1 | Pending invitations and invite links | Archiving revokes every pending invitation and invite link. Anyone who opens one later is told the league or group is archived and not taking new members. | **High** |
| 2 | Membership changes on an archived league or group | Membership can only shrink. Anyone can leave, including the last admin, and admins can remove members. Nobody can be added, promoted or demoted. | **Medium** (high on everything except the last-admin rule) |
| 3 | Organization admins on an archived organization | The same rule: admins can leave or be removed, including the last admin. No new admins. | **Medium** |
| 4 | In-flight competition when a league is archived | Archiving closes the books. Before confirming, the admin sees what is unfinished. Upcoming games are cancelled. Everything else freezes as it is, so unconfirmed results stay unconfirmed and do not count. After archive, results, the schedule, seasons, teams and players can't be changed. Game-issue reports stay open. | **Medium** |
| 5 | Archived rows in "my" lists | One rule for leagues, groups and organizations: show active ones by default, with archived ones one tap away under "Archived (n)". Each archived row is clearly marked. | **High** |
| 6 | Moderating content on an archived entity | Agree with a full text freeze for admins (logo removal stays allowed). A platform-operator takedown is needed before public launch, but not now. | **High** on the freeze, **medium** on timing |
| 7 | Should unarchive exist? | Not now and not planned. Revisit only if users ask. Decisions 1–4 are one-way on purpose, so a future unarchive would not undo them. | **Medium** |

---

## The principle

> **Archived means finished and kept as a record.**
> - **Visitor:** sees exactly what they could see before, clearly labelled "Archived", and cannot join.
> - **Member:** can read everything they could before (history, standings, chat) and can leave. Nothing else.
> - **Admin:** can no longer add, edit, schedule or play anything. They can only take things away: let people leave, remove a member, take down the logo. Archiving settles anything still in progress at that moment, and the admin is shown what that means before confirming.

Two rules follow from this principle and come up repeatedly below:

- **Shrink, never grow or change.** Exits and takedowns stay open. Joining, role changes, edits and new activity are closed.
- **No reveal to outsiders.** For invite-only leagues and groups, the "archived" state is only shown to people who could already see the league or group. Anyone else gets the same answer they would get for an active one.

---

## 1. Outstanding invitations and invite links

**Recommendation:** Archiving a league or group revokes all of its pending invitations and active invite links, which is option (a). Anyone who opens one afterwards sees a specific message: "This league is archived and isn't accepting new members." They do not see a generic "invalid invite". Admins cannot send new invitations, create links or add people directly to an archived league or group.

**Why, in user terms:**
- *The invitee.* Sam got a link to "Spring 2026 Wiffleball" in a group text in March and never used it. In July the league is archived and Sam finally taps the link. Today Sam would join a dead league, get added to a read-only chat, and find nothing happening. With this recommendation Sam sees one clear sentence and is not added.
- *The admin.* Rick posted an invite link with no expiry on the bar's Facebook page. When he archives the league he expects it to be closed to new people. He should not have to remember to hunt down and revoke every link and pending invitation by hand. His invitation list afterwards honestly shows them as revoked.
- *If unarchive is ever added.* A link posted publicly months ago should not quietly start working again. Revoking at archive means unarchiving can never reopen a link nobody remembers sharing.

**Main alternative not picked: (b) leave invites in place and refuse at the moment of joining.** This gives the invitee the same clear message, but it leaves the admin's invitation list showing "pending" invitations that can never be accepted. It would also bring those links back to life if unarchive were ever added. (c), leaving the league joinable, contradicts the principle outright.

**What the invitee sees, in detail:**
- The invite landing page shows that the league or group is archived, without a Join button. It says this instead of "this invite is no longer valid". They were invited, so telling them it is archived reveals nothing they were not entitled to know. People without a valid invite still see nothing.
- A pending invitation in the invitee's notifications behaves the same way when opened.
- Inviters are **not** notified that their invitations were revoked by the archive. The archive itself is the event.

**The product owner must still decide:**
- Is the archived-specific message on the landing page worth the small extra work, or is the generic "this invite is no longer valid" acceptable for the first version? I recommend the specific message, because the client requirements already include this copy.

---

## 2. Membership changes on an archived league or group

**Recommendation:**

| Action | On an archived league or group |
|---|---|
| A member leaves | **Allowed** |
| An admin leaves | **Allowed, including the last admin** (see below) |
| An admin removes a member | **Allowed** |
| An admin adds a member (direct add, invitation or link) | **Refused**, with "This league is archived and isn't accepting new members" |
| An admin promotes or demotes someone | **Refused**, with "This league is archived and can't be edited" |

**Why, in user terms:**
- *A member who wants it off their list.* Jo played one season in 2026 and does not want the league in her account forever. Leaving is the only real way out. The archived-items filter (decision 5) only hides it. She must be able to leave.
- *Privacy.* Alex no longer wants to be publicly listed as a member of a public league that was associated with someone who harassed him. Leaving removes him from the member list. Before he confirms, the leave dialog must tell him that **his name stays on past game rosters and results**: history is not rewritten, as the existing leagues requirements already say. For an invite-only league or group, the dialog should also warn that he will no longer be able to see its chat and history.
- *An admin cleaning up.* After the league ended, Rick learns that a former member is still reading the archived chat to find out other players' details. Removing a member is a safety tool. It only takes access away, so it fits "shrink, never grow".
- *Role changes.* On an archived league an admin can do almost nothing, so promoting or demoting someone has no purpose. It would also give a disgruntled co-admin a way to change who controls the logo takedown.

**The last admin.** On an active league or group, the last admin cannot leave until they promote someone, because something running needs a person in charge. On an archived one nothing is running. If we kept the rule and also refused promotions, Maya, the sole admin of her disbanded Friday group, could never leave. I recommend that **the last admin may leave an archived league or group**. If they do, it has no admin. For a league, the organization's admins still hold admin powers over it. For a group nobody does, and an abusive logo would then need the platform-operator path (decision 6).

**Main alternative not picked:** keep the last-admin rule and allow promotion on archived entities so the last admin can hand over before leaving. That forces Maya to push an admin role onto someone else just so she can get out, and it reopens role changes that otherwise have no purpose.

**The product owner must still decide:**
- Accept that an archived group can end up with no admin. **I am only medium-confident here.**
- Whether the "you were removed" notification still goes out when someone is removed from an archived league or group. I recommend yes. Nothing about removal changes because of archive.

---

## 3. Organization admins on an archived organization

**Recommendation:** The same rule as decision 2. An admin of an archived organization can **leave**, including the last admin, and can **remove another admin**. **Adding** an admin, by direct add or by email, is refused.

**Why, in user terms:**
- Archiving an organization does **not** archive its leagues. Leagues already running under it keep running, and the organization's admins keep admin powers over every one of them. So the organization's admin list still decides who controls live leagues. Removing someone who has left the club is a real security need. Example: Rick's former bar manager should no longer be able to forfeit games in a league that is still running.
- Adding an admin is not needed. Anyone who has to help run a still-active league can be made an admin of that league directly.
- Leaving follows decision 2. When the bar closes, Rick should be able to remove the organization from his account.

**Main alternative not picked:** freeze the organization's admin list entirely. That would lock in power over still-running leagues with no way to take it away.

**The product owner must still decide:**
- **Should an organization be archivable while any of its leagues are still active?** The rest of this decision depends on that answer. Today it is allowed, which creates the odd case of an "Archived" organization page listing leagues that are still playing, and confuses visitors. My lean is to **refuse, with a message listing the active leagues to archive first.** That matches the original plan ("to stop using an organization, admins archive the leagues underneath it"). It also means an archived organization is always fully dormant, which makes this decision simpler. **I am unsure** whether admins would find this blocking annoying in practice.

---

## 4. In-flight competition activity when a league is archived

**Recommendation: archiving closes the books.** Everything is settled at the moment of archive. Nothing competitive happens afterwards.

**Before archiving: show the admin what is unfinished, then let them go ahead.** The archive confirmation already requires typing the league name. It should also show a short summary of what is still open, with links to each item:
- "6 upcoming games will be cancelled and their players told."
- "3 results are waiting for confirmation. They won't count in the final standings unless you confirm them first." Admins can already confirm on a captain's behalf.
- "2 games were played but never reported. They will stay without a result."

Archiving is **warned about, not blocked**. A commissioner closing a season where one captain never came back should not have to chase that captain to finish.

**At the moment of archive:**

| Item | What happens |
|---|---|
| Games scheduled in the future | **Cancelled.** Players are told, and the games appear cancelled in calendar feeds. |
| Games in the past that were never reported | Left as they are and shown as "No result". |
| Results reported but not confirmed | **Frozen as unconfirmed.** Shown as "Unconfirmed". They do not count in standings. |
| Confirmed results and forfeits | Final. Standings are final. |
| Chat | Already becomes read-only (no change). |
| Group game series | Already ended when a group is archived (no change). |

**After archive:**

| Action | After archive |
|---|---|
| Report, confirm or dispute a result; forfeit; reschedule; schedule a new game | **Refused** |
| Create or edit seasons, teams, rosters or players | **Refused** |
| Edit the score of a game in the archived league | **Refused**. Standings are calculated from current scores, so allowing score edits would let "final" standings keep moving. (This isn't in today's inventory; see "Other things noticed".) |
| Report an issue with a game, including conduct | **Allowed.** It changes nothing in the record. It is a message to the people responsible, and a conduct problem at the last game of the season is exactly when it is needed. |

**Why, in user terms:**
- *Final standings mean final.* Rick archives the league and posts "Congrats to Red, champions!" in the bar. If Blue's captain could confirm a result two weeks later, the champion could change after the trophy is handed out.
- *A dispute after archive would break things.* Disputing clears the report so that it can be reported again. On an archived league nobody can report again, so the game would be left permanently empty.
- *Nobody gets stuck waiting.* A captain who gets "your result was reported" just before the archive and taps Confirm afterwards sees "This league is archived and can't be edited". This is the same experience as anything else in an archived league.
- *Upcoming games.* If a league is archived with games still on the calendar, those games should not keep sending "starting in 2 hours" reminders for something that will never be played. Cancelling them and telling players is the honest outcome.

**Main alternatives not picked:**
- *Keep confirm and dispute open for results reported before the archive* (or for a grace period). This keeps standings completable, but it leaves one competition door open after the admin said "finished". It also adds a time-based rule users can't see. The admin already has the tools to finish these before archiving, and the summary tells them to.
- *Block archiving while anything is unfinished.* This is safe but hostile when a captain has disappeared, and the admin can always resolve the items themselves.
- *Leave future games on the schedule.* This produces games that can never be played, reported or cancelled, and keeps sending reminders for them.

**The product owner must still decide:**
- **How players are told.** Option A: each player gets the existing "game cancelled" notification for each cancelled game. That needs no new notification type, but someone on a 10-week schedule could get 10 notifications at once. Option B: every member gets one new "This league was archived" notification, which says that upcoming games were cancelled. **My lean is B.** It also tells members why the chat went quiet. It does add a new notification type and its copy.
- Whether the same treatment applies to **group** games that were logged ahead of time and are still in the future. My lean is no: those games belong to the members who logged them, and the group's recurring series have already ended. **I am unsure** here.
- Whether captains whose result is frozen as "Unconfirmed" should be notified. My lean is no. The single archive notification covers it.

---

## 5. Archived rows in "my" lists

**Recommendation:** Use one rule for my leagues, my groups and my organizations. **By default show only active ones.** Under the list, show **"Archived (n)"**. One tap reveals the archived ones, each with an "Archived" label, sorted by most recently archived.

**Why, in user terms:**
- *Clutter.* Rick creates a new league every season. After two years he has eight archived leagues and one active one. If they all sat in his default list, the league he runs today would be hard to find.
- *Finding history.* Jo wants to look up who won the 2026 summer league. It was invite-only, so "my leagues" is the **only** way back to it. Hiding archived rows completely would cut her off from her own history.
- *Consistency.* Today leagues and groups show archived rows and organizations hide them. Users should not have to learn three behaviours.
- Removing something permanently from your list is what **leaving** is for (decisions 2 and 3).

**Main alternatives not picked:** *Show archived rows inline with a marker* is simple but gets noisy for regular commissioners. *Hide archived rows completely* loses invite-only history.

**The product owner must still decide:** nothing beyond accepting the rule. Public discovery (browsing public leagues and organizations) keeps hiding archived ones. That is already the case and is the right call.

---

## 6. Moderating content on an archived entity

**Recommendation:** **Agree with the earlier "full freeze" decision.** Admins of an archived league, group or organization cannot change its name or description. They can still remove its logo, as already decided. A **platform-operator takedown** is the remedy for abusive content. It is **not urgent today**, because nothing is deployed and there are no users, but it **must exist before real users can create public pages**.

**Why, in user terms:**
- *Deface-then-archive.* Someone takes over an organization admin's account, or a disgruntled co-admin acts, and renames a public organization to a slur, then archives it. Under a full freeze nobody, including the organization's genuine admins, can undo that. Archived organization pages and public leagues are readable by anyone, including signed-out visitors. Today the only fix would be a manual database change. That is why the operator path is a launch requirement rather than "someday".
- *Why not let admins clear the description?* It covers only half the problem. A name can't be blank, so a narrow "clear description" action does nothing about an abusive name. In the deface-then-archive case, the person holding admin powers may be the abuser. It also breaks the clean "archived means frozen" rule for a partial fix.
- *What the operator should be able to do* (product scope only): replace the name with a neutral placeholder, clear the description, remove the logo, and hide the page from visitors entirely. The last one is needed when the page itself is the problem.

**Main alternative not picked:** a narrow admin action to clear the description, for the reasons above.

**The product owner must still decide:**
- Whether users get a **"Report this page"** entry point when the operator path is built. Without one, operators only hear about abuse through support. My lean is yes, together with the operator path.
- Whether, alongside the operator path, an admin should be able to **remove a placeholder player's name** from an archived league for privacy, as a takedown. Placeholders are real people added without their consent, and the person may ask to be removed. My lean is to handle this through the operator path for now. **I am unsure.**

---

## 7. Should unarchive exist?

**Recommendation:** **Not now and not planned.** Revisit only if real users ask. Keep archive permanent and say so plainly in the confirmation.

**Why, in user terms:**
- The main case archive was designed for is end-of-season retirement. Rick archives Spring 2026 and creates a new league for Fall. This case does not need unarchive.
- The most likely need is an **accidental archive**. That is already guarded by typing the league name, and the pre-archive summary in decision 4 makes the consequences concrete before the admin confirms.
- A group that disbands and later reforms can start a new group. It loses the old member list and history, which is the real cost. This is the case most likely to make users ask for unarchive.

**What this means for 1–4:** the recommendations are one-way on purpose, so they stay correct even if unarchive is added later:
- Revoked invitations and links **stay revoked**. The admin creates new ones. (This is the main reason decision 1 revokes rather than refusing at join time.)
- Cancelled games **stay cancelled**. Unconfirmed results stay unconfirmed until someone reports again.
- People who left or were removed **stay gone**.
- Unarchive would only reopen chat and editing, and it would need an admin. A group whose last admin left (decision 2) could then only be unarchived by an operator.

**Main alternatives not picked:**
- *Build unarchive now.* It adds a whole set of "what comes back?" questions for a need nobody has expressed yet.
- *Never.* Ruling it out costs nothing to keep open, and the recommendations above don't depend on it.

**The product owner must still decide:** whether an **"undo" for a few minutes right after archiving** is worth having as a cheaper safety net than full unarchive. My lean is no for now, because typing the name is enough.

---

## Other things noticed (for the product owner's awareness)

- **Game-level edits are outside today's inventory.** The inventory covers actions on the league, group and organization themselves. It does not cover score edits, cancelling a game, or other changes made directly on a game that belongs to an archived league. Since standings are calculated from current scores, decision 4 needs these frozen for league games too. Otherwise "final" standings can still move.
- **Copy needed (i18n):** the archived landing-page message for invites, "isn't accepting new members", "can't be edited", the pre-archive summary lines (upcoming games, unconfirmed results, unreported games), the leave-dialog notes ("your name stays on past games"; "you'll lose access to chat and history" for invite-only), the "Archived (n)" toggle and the "Archived" / "Unconfirmed" / "No result" labels. If option B in decision 4 is chosen, the "league archived" notification is also needed. Several of these already exist in the client leagues requirements, so they should be reused rather than reworded.

---

## Suggested ordering (from the user's point of view)

1. **Join paths first (decision 1, plus refusing adds in decisions 2 and 3).** This is the most visible hole today: strangers can join a finished league through an old public link. It is also where the principle shows most clearly.
2. **Close the books on competition (decision 4)**, including freezing score edits on archived leagues' games and the pre-archive summary. This protects the integrity of final standings, which is the main reason commissioners archive.
3. **Exits and the last-admin rule (decisions 2 and 3).** Leaving and removing already work today. Only the "last admin may leave" change and the refusal of role changes are new, so this can follow.
4. **"My" lists (decision 5).** Build this with the league, group and organization screens. The client does not show these lists yet, so nobody sees the inconsistency today.
5. **Operator takedown (decision 6)** is a launch blocker but not needed for development. **Unarchive (decision 7)** is not planned.
