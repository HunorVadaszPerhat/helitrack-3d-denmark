# ADR 0030 — Emergency Access: One Step up, Checked at Each Request

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.6.5 — Emergency access

## Context
Roles keep duties apart ([ADR-0027](0027-role-model.md)). But at night the only operator can fall ill while an aircraft is overdue. Then a strict system is dangerous, and people share passwords.

Hospitals know this as "break glass": [the access is there at once, and a review of the records follows](https://hipaa.yale.edu/security/break-glass-procedure-granting-emergency-access-critical-ephi-systems). Done when: "Access ends on time and appears in the auditor's queue."

## Decision
**One step up, and never to another duty.** An observer works as operator, an operator as supervisor. Investigator, administrator and auditor get nothing: they would lose the distance that their role is for. Nobody climbs on from there, because the next role is always that of the normal one.

**Nothing has to happen for it to end.** There is no timer that takes something away, and nothing in the token. At each request, `EmergencyAccessFilter` compares the time with the end, and adds the permissions for this one request. If anything fails, it is over. From the end on, the same token is refused. NIST SP 800-53 also wants such access to [end automatically after a set time](https://tenable.com/audits/references/800-53/AC-2%282%29).

**60 minutes at most,** checked by the service and by the database. It cannot be made longer. Who needs more starts again, with a new reason and a new entry in the queue.

**First the record, then the access.** If the database does not answer, nobody gets it. One that has begun goes on without the database, and also after a restart of the backend, to the same end.

**The notice** is a line on every page of those who see records, within 5 seconds. Without the reason: that can say more than each colleague should know.

**The queue** shows the oldest first, and also those that still go on. An entry leaves it only with a review: once, by another user, after the end, with a comment. The auditor can now change this one thing. Nobody who can have emergency access can review.

**In the audit trail it has a role of its own,** such as `OBSERVER as OPERATOR (emergency access 7)`. So the auditor sees with one click what was done with it, and not what else the same user did that day. The start with its reason is in the trail as well, under the normal role.

**The page loads again at the start and at the end,** so that nothing restricted stays on the screen. The server does not rely on this.

## Rejected Options
- **A shared emergency user with a password in a sealed envelope:** works also without the sign-in service, and is [what AWS describes](https://docs.aws.amazon.com/wellarchitected/latest/devops-guidance/ag.sad.5-implement-break-glass-procedures.html) for losing the normal way in. But the records would not say who it was.
- **Another role in Keycloak for a time:** an administrator has to do it, and to undo it. Tokens go on for up to 6 minutes.
- **A second person who allows it first:** safer, and no help if nobody is there. That is the case it is for.
- **All permissions in an emergency:** simple, and gives somebody in a hurry the system and the audit.
- **A timer that ends it:** stops with the backend.
- **Notices by e-mail or phone:** the strongest next step. It needs a mail server, which a closed site may not have.

## Consequences
- **The review comes after the damage.** Whoever wants to misuse it can look for up to 60 minutes. It is noticed, not prevented.
- **If nobody has HeliTrack open, nobody sees the notice.** The queue and the log of the backend have it.
- No colleague can stop it directly. A change of the role does, after up to 6 minutes, see the [runbook](../runbooks/emergency-access.md#stop-somebody-else).
- It can be used again and again. Each one is an entry that somebody has to review.
- It needs the sign-in service, the database and a working token. It does not help if these are away.
- **It does not count for the WebSocket,** which stays open and would keep the permissions after the end. Our pages ask with normal requests, so they show everything.
- Other open tabs of the same user keep what is on the screen until they ask again, which the picture does every few seconds. A page that does not ask again keeps it.
- A database superuser can delete an entry from the queue. The start is also in the audit trail, where that is noticed.
- **The end by time leaves no record of its own.** It follows from the start.
- One person with two users can review their own. Nobody notices that ([ADR-0027](0027-role-model.md)).

## Traceability
- Feature 3.6, Sub-task 3.6.5, `HT-SEC-01`, `HT-SEC-02`
- Done when "access ends on time and appears in the auditor's queue": `EmergencyAccessTest` asks every endpoint before, during and after
- Limits, restart, and without a database: `EmergencyAccessServiceTest`
- The page: `EmergencyAccessBar.test.tsx`, `AuditPage.test.tsx`. With real users: `emergency.spec.ts`
- Operation: [Emergency Access Runbook](../runbooks/emergency-access.md)
