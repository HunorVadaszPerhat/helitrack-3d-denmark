# ADR 0014 — Tactical Exchange: Nothing Leaves Without a Rule

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.3.5 — Tactical exchange (`HT-RAP-03`)

## Context
Other systems should see our tracks, and we should see what they report. Cursor on Target (CoT) is a small XML message for that, and the TAK applications (ATAK, WinTAK) read it. But a track that has been sent cannot be called back, and some aircraft must not be shown to others. So what matters most is what does not leave.

CoT as spoken by these clients has no sign-in and no encryption of its own.

## Decision
**Release rule** (`ReleasePolicy`). A track leaves only if all of these are true:

| Condition | Default |
|---|---|
| The exchange is switched on | off |
| It is of the released kind, either LIVE or SIMULATED | SIMULATED |
| Its identity has been assessed and is on the list | the list is empty |
| Its address is not on the list of withheld aircraft | the list is empty |
| It was seen within the last 60 s | |

- **The code enforces it.** Only `ReleasePolicy` can create a `ReleasedTrack`, and the encoder accepts nothing else. Sending an unreleased track does not compile.
- **The rule is checked before every update** (2 s). A track that is no longer allowed is removed from the clients at once.
- **Little is sent:** position, movement, height, callsign, address, track number, identity and type. Not sent: which sensors see the aircraft, who set the identity, and why.
- **One kind of data per server** (Design Rule 6). Replayed tracks can never be released. Simulated ones say so in name and remarks.
- **A mistake in the settings stops the backend**, instead of releasing too much or too little.

**Transport** (`CotServer`): CoT 2.0 as XML over TCP, port 8087, like a small TAK server. It listens on this computer only, and that cannot be configured until sign-in and encryption exist (Feature 3.6).

**Received contacts** are not trusted:

- They are shown as EXTERNAL, with what the sender *claims*. They never become a track, change one, or go out again to other clients.
- Sizes, counts (500) and time on screen (5 minutes) are limited. Document types and external entities are off.
- Anything that is not CoT closes the connection, so a web page cannot use the browser to send contacts.

**Error radius.** MITRE describes `ce` as 1 sigma, FreeTAKServer as 95%. We send the 95% radius: a client that expects 1 sigma then shows our position as worse than it is, never as better.

## Rejected Options
- **Multicast**, the other usual way: anyone in the network would receive it, and nobody would know who.
- **Connecting to an existing TAK Server:** it needs certificates, which belong to Feature 3.6.
- **A list of what must *not* leave:** whatever is forgotten there would leak.
- **Feeding received contacts into the track fusion:** anyone could then create tracks.
- **The protobuf form of CoT:** smaller, but every client also reads XML.

## Consequences
- Every program on this computer can connect and sees the released tracks.
- A client can use the uid of another one and replace its contact.
- A client keeps the last positions for up to 60 s after the connection is lost, and whatever it stores itself stays there.
- Which track was released to which client is in the log, not in the database. Audit comes with Feature 3.6.
- Aircraft seen only by radars without an address are never released.
- Tested with PyTAK, an open-source client library, and the message parser of taky, an open-source TAK server. Not yet tried with ATAK or WinTAK.
