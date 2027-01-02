# Emergency Access Runbook

Work in the next higher role for a short time, and review it afterwards (Sub-Task 3.6.5). Why it works this way: [ADR-0030](../adr/0030-emergency-access.md).

| Your role | In an emergency you work as |
|---|---|
| `observer` | `operator` |
| `operator` | `supervisor` |
| All others | – |

## Use it
**Only if it cannot wait and nobody with that role can be reached.** If you need it often, you need another [role](roles.md).

1. Press **Emergency access…** at the top of any page.
2. Write what has happened, and choose 15, 30 or 60 minutes. Never enter names of people on board.
3. The page loads again. The red bar says until when it goes on.
4. Hand over to somebody who has the role, and press **End it now**.

At the end, the page loads again, and what you have not saved is lost. If 60 minutes are not enough, start again with a new reason. It cannot be made longer while it goes on.

Operators, supervisors, investigators and auditors see at once who has it, without the reason. They only see it with HeliTrack open.

## Review it
As `auditor`, open **Audit**. The oldest one that nobody has reviewed is at the top.

1. Read the reason.
2. Press **Show what … did**. These are all records of this emergency access, and only these.
3. Ask somebody who was there. A reason alone proves nothing.
4. Say whether it was justified, and how you know. **This cannot be changed later.**

It can be reviewed when it is over, once, and not by the user who had it. HeliTrack does nothing after "No": what follows is for people to decide.

**Look at the queue every working day.** Nobody is told outside of HeliTrack.

## Stop somebody else
There is no button for it. As administrator of the sign-in service, give the user another role. The emergency access is over when the old token ends, after up to 6 minutes:

```bash
./infra/scripts/create-user.sh obs-1 --role auditor
```

**Do not give back the old role before the time of the emergency access is over,** or it goes on. To lock the user out: [Sign-in Runbook](sign-in.md#administration). If it cannot wait 6 minutes, stop the backend.

## Is the queue complete?
Each start is also in the [audit trail](audit.md), where nobody can delete it unnoticed: `CHANGE POST /api/v1/emergency-access`, with the reason. Compare the two at each audit. The log of the backend has a warning with `Emergency access` for each one, too.

## If something does not work
| What you see | Reason |
|---|---|
| No button "Emergency access…" | Your role has no next one, or you have emergency access already |
| `HT_EMERGENCY_ACCESS_UNAVAILABLE` with status 503 | The database does not answer. What cannot be recorded does not start. One that goes on already is not affected, unless the backend starts again |
| `HT_EMERGENCY_ACCESS_REFUSED` with status 409 | The detail says why: for example, you have it already, or it is not over yet |
| The live picture over the WebSocket still shows nothing restricted | Intended, see the ADR |
