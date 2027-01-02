# ADR 0012 — Track Identity: Simple Rules, Operator Wins, Record Before Change

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.3.3 — Identity and symbols (`HT-HMI-02`)

## Context
An operator needs to see whose side each aircraft is on: friend, neutral, unknown or suspect. The identity comes from a rule or from a person, and it must be possible to find out later who changed it, when and why. Symbols must follow APP-6 and stay legible at 100% and 200% zoom.

Real identification uses encrypted answers (Mode 5) and flight plans. We have neither: all we get is what an aircraft says about itself, and that can be faked.

## Decision
**Rules** (`IdentityRules`), the first that applies wins:

| Rule | Identity |
|---|---|
| Squawk 7500 (unlawful interference) from any source | SUSPECT |
| ICAO address is on the list of own aircraft | FRIEND |
| A callsign is received | NEUTRAL |
| Otherwise | UNKNOWN |

- **A person wins.** No rule replaces an identity set by hand, until an operator releases it.
- **Suspicion does not end by itself.** A pilot can be forced to change 7500 back, so only an operator can clear it.
- **Record before change.** Each change is first written to `identity_change`; if that fails, the change does not happen. We prefer an identity that is out of date to one that nobody can explain. Positions are not affected by a database outage.
- **Append-only.** A database trigger refuses `UPDATE`, `DELETE` and `TRUNCATE`.
- **The operator names the aircraft.** A change by hand carries the ICAO address seen on the screen and is refused if the track is a different aircraft by now.

**Symbols** come from milsymbol 3.0.7 (MIT licence, no dependencies), as APP-6 (D) codes:

- Each identity has its own frame shape as well as colour, and lists and labels also say it in words.
- The letter S in the symbol marks simulated tracks.
- On the globe, symbols are drawn in front of all labels.
- Images are drawn for the actual device pixels, and the globe no longer renders at reduced resolution (`useBrowserRecommendedResolution={false}`).

## Consequences
- The rules sort traffic; they prove nothing. A faked address on the list of own aircraft is shown as FRIEND.
- Until sign-in exists (Feature 3.6), the operator name is whatever was typed.
- The trigger stops mistakes and the application, not someone with the owner role. The audit trail of 3.6.4 has its own copy of each change, with a hash chain ([ADR-0029](0029-append-only-audit.md)).
- Identities live in memory and belong to a track. After a restart, or when an aircraft is lost and gets a new track number, the rules start again and a decision by hand has to be repeated. The old record stays.
- All helicopters get the civil helicopter icon, because we do not know which are military. Other aircraft get an empty frame.
- Within 15 km the globe shows the 3D model instead of the symbol; the identity is then in the label.
- Symbols are never covered by a label, but labels can still cover each other when many aircraft are close together. Zoom in, or use the list.
- The symbol library is about 200 kB compressed, so it is loaded after startup. On a high-resolution screen the globe draws up to four times as many pixels as before.
