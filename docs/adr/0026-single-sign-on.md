# ADR 0026 — Single Sign-On: Nothing Answers Without a Token

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.6.1 — Single sign-on

## Context
Until now, whoever could reach the computer could see everything and do everything, and typed any name into the field "Operator". That was acceptable only because HeliTrack listens on localhost.

`HT-SEC-01`: "The system shall deny access by default on every interface." Done when: "A scan finds no API endpoint or WebSocket destination that answers without a token."

The danger named in the roadmap is a stolen session or token.

## Decision
**[Keycloak](https://www.keycloak.org/) 26.8.4 knows the users, HeliTrack does not.** No password ever reaches our code. Keycloak runs in the same Compose stack, with its own database and role in the PostgreSQL that is there already. All its settings are in one file in Git, `infra/keycloak/helitrack-realm.json`, without any secret or user.

**Authorization code flow with PKCE (S256).** The code in the address is useless to a thief, because only the page that has asked can exchange it. [RFC 9700](https://www.rfc-editor.org/rfc/rfc9700.html) requires this for browser clients, and forbids the password grant. Keycloak refuses everything else: no PKCE, `plain`, a token in the address, a password sent by a program, another return address.

**Short life.** An access token lasts 5 minutes. A refresh token works once. A session ends after 30 minutes without use, and after 12 hours in any case. That is stricter than the 1 hour and 24 hours that [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html) recommends for two factors.

**A second factor for everybody:** a one-time code from a phone (TOTP), set up at the first sign-in. Each code works once.

**Deny by default in the backend.** One rule: every request needs a valid token. Signature, issuer, audience, times and user name are checked. This holds also for addresses that do not exist. The only exceptions:

| Open | Why it is no hole |
|---|---|
| `GET /actuator/health/liveness` and `/readiness` | Say only `UP` or `DOWN`. Container platforms cannot sign in |
| The handshake of `/ws/airspace` | A browser [cannot send a token with it](https://docs.spring.io/spring-framework/reference/web/websocket/stomp/authentication-token-based.html). Nothing is answered before the first frame with a valid token |

**WebSocket:** the token is in the `CONNECT` frame. A client can subscribe only to the known destinations, each by its full name, and can send nothing. Without that, any client could have sent invented aircraft to all others: the broker passes on what arrives at a topic. The connection closes when its token ends.

**The name comes from the token.** The fields for the operator are gone from the pages and from the API. Everything that is recorded from now on says who was signed in.

**The scan asks the running server what it has,** so an endpoint added next year is scanned as well. It tries 11 kinds of invalid credentials on each. A request mapping is not the only thing that can answer: with the standard setup, Spring Security itself answered `/.well-known/oauth-protected-resource` and `/logout` without a token. Both are removed. The scan therefore also holds the exact list of filters and servlets. If a new version of Spring brings another one, the test fails and somebody has to look.

**When the sign-in ends, the page stays** and says so in a banner. Going to the sign-in page by itself would throw away what an operator is typing.

## Rejected Options
- **Backend for frontend:** the tokens stay in the server, the browser has only a cookie. [RFC 10017](https://www.rfc-editor.org/rfc/rfc10017.html) (August 2026) strongly recommends this for sensitive applications, and does **not** recommend tokens in the browser for them. It is the safer design: hostile script in the page cannot carry a token away. It also needs sessions in the server, protection against forged requests, and a second way in for the terminal and other programs. As long as HeliTrack is reachable only from the same computer, we accept the simpler design. **This has to be decided again before HeliTrack leaves localhost (Feature 3.7).**
- **Our own table of passwords:** resets, lockouts, second factor and sessions are work that others have done and tested for years.
- **Tokens in local storage:** simpler after a reload, but every script can read them, also days later. They are only in memory. After a reload, Keycloak remembers the browser and sends it back at once.
- **Token in the WebSocket address:** addresses are written into logs.
- **[keycloak-js](https://www.keycloak.org/securing-apps/javascript-adapter):** works with Keycloak only. [oidc-client-ts](https://github.com/authts/oidc-client-ts) 3.5.0 (Apache License 2.0) works with every OpenID Connect service.
- **Keycloak in development mode:** starts with less setup, but leaves out safety checks.
- **Passkeys instead of codes:** better, because a false sign-in page cannot steal them. They need a real host name and HTTPS on other computers. To be added with Feature 3.7.

## Consequences
- **Tokens are in the browser's memory.** Hostile script in the page could use or copy them for as long as they live. There is no content security policy yet.
- A one-time code can be given to a false sign-in page. NIST asks for a phishing-resistant option.
- **If Keycloak is down, the pages go blind after at most 5 to 6 minutes,** and new pages do not open. The backend goes on watching, but nobody sees its alarms here. The pages say so, and recover by themselves. There is only one Keycloak (Feature 3.7).
- A stolen access token works until it ends, and the backend allows 60 seconds more for clocks that differ. Signing out does not recall it.
- After a sign-out, other open pages notice it within about 3 minutes.
- Everybody who can sign in may still do everything. Roles come with Sub-Task 3.6.2.
- The backend trusts Keycloak that two factors were used. It does not check it again.
- The administrator of Keycloak itself has a random password in a local file, but no second factor.
- The person who takes over a shift is still a typed name. Names recorded before this sub-task were typed as well.
- Keycloak reads the realm file only once, when its database is empty. Later changes need a step by hand, see the runbook.
- Plain HTTP, so localhost only. Kafka and the port for TAK clients (off by default) have no sign-in of their own.

## Traceability
- Feature 3.6, Sub-task 3.6.1, `HT-SEC-01`, `HT-PLT-02`
- Done when "a scan finds no API endpoint or WebSocket destination that answers without a token": `NothingAnswersWithoutTokenTest`
- Only PKCE, no shortcut, real first sign-in with one-time code, renewal in two pages, sign-out: `sign-in.spec.ts`
- Renewal, outage and end of a sign-in on the page: `signIn.test.tsx`
- Operation: [Sign-in Runbook](../runbooks/sign-in.md)
