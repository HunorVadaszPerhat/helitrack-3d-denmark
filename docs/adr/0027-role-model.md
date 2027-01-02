# ADR 0027 — Role Model: One Role per User, One Rule per Endpoint

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.6.2 — Role model

## Context
Since Sub-Task 3.6.1 we know who somebody is. But whoever could sign in could do everything.

The roadmap names six roles, "with duties kept apart". Done when: "A generated matrix tests every endpoint against every role."

## Decision
**Six roles, six permissions.** A role is a function in the organisation, a permission is a kind of work:

| | Observer | Operator | Supervisor | Investigator | Administrator | Auditor |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| `SEE_PICTURE`: what is happening now | yes | yes | yes | yes | – | – |
| `SEE_RECORDS`: what people decided and did | – | yes | yes | yes | – | yes |
| `SEE_FEEDS`: do the sources work? | yes | yes | yes | yes | yes | – |
| `HANDLE_TRAFFIC`: alarms, flights, searches, identities, log | – | yes | yes | – | – | – |
| `APPROVE_EXCEPTIONS`: switch off an alarm or an airspace for a time | – | – | yes | – | – | – |
| `RUN_SYSTEM`: diagnosis, metrics, reference data | – | – | – | – | yes | – |

**Duties kept apart** means here:
- Who investigates or audits cannot change anything, so nobody can change their own evidence.
- Who works with an alarm cannot approve an exception from it. A supervisor does, and the name now comes from the token. Until now, it was typed.
- Who runs the system sees no aircraft and no records.
- [NIST SP 800-53, AC-5](https://csf.tools/reference/nist-sp-800-53/r5/ac/ac-5/) gives the same example: those who administer access should not also administer the audit.

**Exactly one role per user.** With free combinations, somebody would have to write down and check which of them are forbidden. With one role, a person who is both operator and auditor has two users, and the log shows in which function something was done. A token with two roles gives no access at all: taking one of them would be a guess.

**One table, and everything else is refused.** `AccessRules` has one line for each endpoint, with its exact address. No line: nobody gets an answer. There are no lines for groups of addresses such as `/api/v1/alerts/**`, because these would open a later endpoint without a decision. [OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html) and [Spring](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html) recommend to refuse by default. Somebody who is signed in gets 403 also for an address that does not exist, so the answer does not show what there is.

**The matrix is measured.** `AccessMatrixTest` starts the real server and asks every endpoint and every WebSocket destination with a token of every role. The answers must be the same as in the [published matrix](../verification/access-matrix.md). So a change of access is always a visible change of a document. A test that only compared answers with our own table would agree with every mistake in the table. That is why the separation of duties is checked against rules that are written by hand in the test.

**The page asks the server what its user may do** (`GET /api/v1/access`), and hides the rest. It has no list of roles itself. This is only for comfort: every request is checked again. An observer sees an alarm, but hears no sound, because only somebody else could stop it.

**Roles are in Keycloak,** and the access token carries them. HeliTrack stores no users.

## Rejected Options
- **Annotations at each method:** closer to the code, but a forgotten one is easy to miss, and nobody sees all rules together.
- **Several roles per user with a list of forbidden pairs:** more flexible, and one more list that can be wrong.
- **A role hierarchy where the administrator can do everything:** usual, and the opposite of duties kept apart.
- **Reading the matrix from the rules instead of measuring it:** would not notice a wrong filter order.
- **Rules in Keycloak or a policy engine:** useful with many applications. For one, it is a second system that must be up for each request.

## Consequences
- **A role decides about kinds of data, not about single aircraft.** Whoever sees the picture sees all of it. Labels came with Sub-Task 3.6.3 ([ADR-0028](0028-release-labels.md)).
- **The Keycloak administrator can give every role to everybody, also to themselves.** This is a different account than the role `administrator`, which cannot do that. It is written into the events of Keycloak, which the same account can delete. Sub-Task 3.6.4 deals with records that nobody can change.
- One person with two users is not noticed.
- After a change of role, an access token that is out already works with the old one, for up to 6 minutes.
- An administrator sees the first bytes of rejected messages (`/diagnostics/dead-letters`). These can contain a position.
- Suppressing or clearing an alarm is the work of an operator. Since Sub-Task 3.6.4, the audit trail records who did it ([ADR-0029](0029-append-only-audit.md)).
- In an emergency, an observer or operator can work one role higher since Sub-Task 3.6.5 ([ADR-0030](0030-emergency-access.md)).
- Existing users are lost: the realm file is read only when the database of Keycloak is empty.
- The rules for HEAD and OPTIONS are the same: there are none, so they are refused.
- Kafka and the port for TAK clients (off by default) have no roles. What leaves through TAK is limited by the release rule of [ADR-0014](0014-tactical-exchange.md).

## Traceability
- Feature 3.6, Sub-task 3.6.2, `HT-SEC-01`
- Done when "a generated matrix tests every endpoint against every role": `AccessMatrixTest`, [Access Matrix](../verification/access-matrix.md)
- One role only, and the same names in Keycloak: `RoleTest`
- What the page shows to a role: `access.test.tsx`. Real users with a changed role: `roles.spec.ts`
- Operation: [Roles Runbook](../runbooks/roles.md)
