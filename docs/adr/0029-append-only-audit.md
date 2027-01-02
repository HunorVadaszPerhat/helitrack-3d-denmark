# ADR 0029 — Append-Only Audit: a Hash Chain, and Its End Kept Somewhere Else

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.6.4 — Append-only audit

## Context
`HT-SEC-02`: the system records who viewed, changed or exported restricted data, and when. `HT-SEC-03`: it detects any change to a stored audit record.

Done when: "Editing or deleting one row as database superuser is detected." A superuser gets past all rights and triggers ([PostgreSQL](https://www.postgresql.org/docs/17/role-attributes.html)). So the change cannot be prevented, only noticed.

## Decision
Three walls, each against somebody else:

| Against | Wall |
|---|---|
| A mistake, or somebody who takes over the application | **Database roles.** `helitrack_audit` can only add records. `helitrack_app` can only read them. Nobody has more, and a trigger also stops the owner |
| Somebody with full rights in the database, who changes or deletes single records | **The hash chain.** Each record has the SHA-256 of itself and of the hash before. All parts are under it, each with its length, so nothing can move from one field to the next |
| Somebody with full rights who calculates the whole chain again, or cuts off its end | **Signed checkpoints outside of the database.** Once a minute, number and hash of the newest record go to a file, signed with Ed25519. The key is not in the database |

A chain alone does not help against the last one: [a shorter or a completely new chain is as valid as the old one](https://www.ietf.org/archive/id/draft-mih-scitt-checkpointed-local-log-00.html). Its end has to be known somewhere else.

**What is recorded**

| Action | When |
|---|---|
| `VIEW` | Somebody asks for something that can be restricted, or subscribes to the restricted live picture. Once in 5 minutes for the same user and address, because pages ask every second |
| `EXPORT` | Somebody gets a file: a handover report, a search pattern. Each time |
| `CHANGE`, `RESULT` | What was sent, and then what came out of it |

**It is a part of the access rules.** Each line of `AccessRules` has a fourth value that says what is recorded. So a new endpoint needs a decision, and nobody can forget to call something. The list for the picture is not an opinion: `RestrictedTrackTest` measures which answers are different with restricted aircraft, and exactly these must leave a trace.

**First the record, then the answer.** If it cannot be recorded, the endpoint is not asked, and the answer is 503.

**If the database does not answer, records wait in memory,** up to 10,000. [NIST SP 800-53, AU-5](https://csf.tools/reference/nist-sp-800-53/r5/au/au-5/) wants a decision here. To stop would be the strict one. But then an operator loses the aircraft because a table cannot be written. The checkpoints go on. If the backend stops before the records are stored, the next check says which numbers are missing. A new record never gets one of these numbers.

**Every record is checked** at the start, every hour, and when the auditor asks.

**Only the auditor sees it** (`SEE_AUDIT`). Above all not the administrator: who runs the system should not see who watches ([AU-9](https://www.tarleton.edu/security-controls-catalog/audit-and-accountability-au/au-9-protection-of-audit-information/)).

**The auditor writes one hash down.** Who controls the whole server has the database and the key. Only something that they cannot reach helps then: a note on paper, or a copy of the file. Lines are only added, so an old copy must be the beginning of the file.

## Rejected Options
- **Triggers that write the records:** the database knows only one user, and nobody can trigger on reading.
- **A call in each controller:** works until somebody forgets it.
- **Row-level security:** hides rows. A superuser sees and changes them anyway.
- **A Merkle tree** ([Crosby and Wallach](https://moodlearchive.epfl.ch/2020-2021/pluginfile.php/2729081/mod_resource/content/1/crosby.pdf)): proves single records without reading all of them. With our numbers, reading all of them takes moments.
- **A public log or a blockchain:** the system must work at a closed site, and the addresses tell who was watched.
- **A record for each request:** more than 80,000 a day for one open page, and the one that matters is lost among them.
- **The names of the aircraft in each answer:** the trail would be a second, larger store of restricted data.

## Consequences
- **The record says which page of data somebody asked for, not which aircraft were in it.** For one aircraft by its address, it does.
- What came in the last minute before a crash has no checkpoint. Until the next start, somebody could cut it off unnoticed.
- **The signature can only be checked with the key,** so only on the server. It says nothing to an outsider.
- The trail is sensitive, too. It has the text of each change, up to 16,000 characters. Nobody must write names of passengers there (`HT-OFF-03`), as in the log.
- **Nothing is ever deleted.** How long records are kept is for the site to decide. A rule that deletes old ones needs a chain that can begin later.
- Refused requests are not recorded. Neither is somebody who reads the database or Kafka directly. Sign-ins and roles are in the events of Keycloak, outside of this chain.
- The export of evidence packages and the replay have no address yet. When they get one, the rule decides.
- **There can only be one backend.** A second one on the same directory does not start.
- The chain also guards the older records of flights and identities: the change is in the trail as it was sent. But nobody compares them automatically.

## Traceability
- Feature 3.6, Sub-task 3.6.4, `HT-SEC-02`, `HT-SEC-03`
- Done when "editing or deleting one row as database superuser is detected": `AuditTest.superuser`
- Each endpoint and role: `AuditTest.everyEndpoint`. First the record: `AuditFilterTest`, `StompTokenGuardTest`
- Chain and checkpoints: `ChainCheckTest`, `SignedCheckpointFileTest`. Outage and crash: `AuditTrailTest`
- A real auditor in a browser: `audit.spec.ts`
- Operation: [Audit Runbook](../runbooks/audit.md)
