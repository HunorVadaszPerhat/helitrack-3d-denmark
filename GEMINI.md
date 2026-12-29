HeliTrack 3D Denmark
Master feature roadmap
From a first Docker container to an offline, assurance-ready platform for helicopter tracking, airspace monitoring and offshore operations.
Phase
Name
Features
Sub-tasks
Gate
Phase 1
Core foundations
7 features
35 sub-tasks
G1
Phase 2
Real-time and spatial
8 features
42 sub-tasks
G2
Phase 3
Enterprise and defence grade
9 features
48 sub-tasks
G3
Revision 2.0, 29 December 2026. Training project, not for navigation.
Chart: Denmark and the North Sea, from 53° to 58° N and 4° to 14° E. Illustrative. Not for navigation.
Aerodrome or air base: EKRK Roskilde, EKCH Kastrup, EKEB Esbjerg, EKKA Karup, EKYT Aalborg, EKSP Skrydstrup, EKRN Bornholm, EKBI Billund
Offshore helideck: Tyra East, Halfdan, Harald, Siri, Syd Arne, Nini
Offshore wind farm: Horns Rev, Anholt
Lines from Esbjerg lead to Tyra East (128 NM), Halfdan and Siri
A ring of 60 NM around Esbjerg marks the radio horizon from the coast for a helicopter at 1,500 ft
Contents
Plan
The roadmap on one page
Technology baseline
How to work with this document
Who it is for and what it must handle
Target architecture
Data sources and their limits
Timeline and effort
What depends on what
Standards and support
Service levels
Verification and assurance
Security and regulation
Environments and delivery
Risks
Turning the work into a new job
Living roadmap
Glossary
Sources
Phase 1: Core foundations
Goal, gate and features
1.1 Engineering foundation and local infrastructure
1.2 Backend skeleton and aviation domain model
1.3 Live surveillance ingest
1.4 Danish helicopter traffic simulator
1.5 Traffic API and operator web interface
1.6 3D globe of Danish airspace
1.7 Pipeline, quality gates and traceability
Phase 2: Real-time and spatial
Goal, gate and features
2.1 Kafka event backbone
2.2 3D flight trails in PostGIS
2.3 Live picture over WebSocket
2.4 Altimetry and weather
2.5 Danish airspace geofencing
2.6 Offshore wind farm obstacle clearance
2.7 Track prediction and conflict alerting
2.8 3D helicopter attitude inspector
Phase 3: Enterprise and defence grade
Goal, gate and features
3.1 Historical replay and investigation
3.2 ADS-B and ASTERIX gateway
3.3 Recognised air picture
3.4 Terrain awareness and warning
3.5 Offshore flight following and search support
3.6 Identity, access control and audit
3.7 Air-gapped Kubernetes delivery
3.8 Throughput, resilience and observability
3.9 Assurance case and verification suite
Document control
Revision 2.0, 29 December 2026. The owner accepted Kafka 4.4, PostGIS 3.7 and TypeScript 7.1, which now form the baseline. The JTS version is corrected, and rules for the AI mentor are new.
Revision 1.0, 29 December 2026. First issue.
This document exists as a PDF and as a Markdown file that can serve as CLAUDE.md. Both hold the same text. The Markdown file gives each figure in words or as a table.
Versions, support dates and regulations were checked on 29 December 2026.
The roadmap on one page
Each feature is one strip, in build order. Finish it, prove it works, then take the next.
Phase 1: Core foundations
ID
Feature
Sub-tasks
Sessions
Needs
1.1
Engineering foundation and local infrastructure
5
6
none
1.2
Backend skeleton and aviation domain model
5
8
1.1
1.3
Live surveillance ingest
5
10
1.2
1.4
Danish helicopter traffic simulator
5
9
1.2
1.5
Traffic API and operator web interface
5
8
1.3, 1.4
1.6
3D globe of Danish airspace
5
9
1.5
1.7
Pipeline, quality gates and traceability
5
10
1.6
Phase 2: Real-time and spatial
ID
Feature
Sub-tasks
Sessions
Needs
2.1
Kafka event backbone
5
8
1.7
2.2
3D flight trails in PostGIS
5
10
2.1
2.3
Live picture over WebSocket
5
9
2.1
2.4
Altimetry and weather
5
9
2.1
2.5
Danish airspace geofencing
6
12
2.3, 2.4
2.6
Offshore wind farm obstacle clearance
5
10
2.5
2.7
Track prediction and conflict alerting
5
14
2.3, 2.4
2.8
3D helicopter attitude inspector
6
9
2.3
Phase 3: Enterprise and defence grade
ID
Feature
Sub-tasks
Sessions
Needs
3.1
Historical replay and investigation
5
12
2.2, 2.5, 2.7
3.2
ADS-B and ASTERIX gateway
6
17
2.7
3.3
Recognised air picture
5
14
3.2
3.4
Terrain awareness and warning
5
14
2.6, 2.7
3.5
Offshore flight following and search support
6
11
2.6, 2.7
3.6
Identity, access control and audit
5
12
2.5
3.7
Air-gapped Kubernetes delivery
5
16
3.6
3.8
Throughput, resilience and observability
6
16
3.3, 3.4, 3.7
3.9
Assurance case and verification suite
5
14
3.1, 3.5, 3.8
A session is three hours of focused work. The whole plan is 24 features, 125 sub-tasks and 267 sessions. Each phase ends at a gate that has to hold before the next phase starts.
Technology baseline
These versions are agreed. Three of them differ from the original brief, and the owner accepted those changes on 29 December 2026.
Kafka 4.4 replaces 3.9. Version 3.9 left the project's list of supported releases in July 2026. The current Strimzi operator accepts Kafka 4.3 and 4.4 only, so 3.9 could not be deployed in the air-gapped feature.
PostGIS 3.7 replaces 3.5. Same database, PostgreSQL 17. The community image stopped building 3.5 in October 2026, so it no longer receives rebuilt base images.
TypeScript 7.1 replaces 5.7. Vite's React template already ships it. Some tools still need the older compiler, so generate the API client with orval, or with openapi-typescript in a folder of its own.
Nothing was built before the change, so nothing has to be migrated. Write the three reasons into the first decision records in 1.1. Later upgrades happen in one planned step per gate, each with its own record.
Component
Version
In the brief
Status on 29 December 2026
Java
25
25
Long-term support release; Temurin builds until September 2033
Spring Boot
4.2.1
4.2.1
Newest release; open-source support until 31 December 2027
Hibernate Spatial
7.4.18
7.x
Version managed by Spring Boot 4.2.1
JTS
1.19.0
7.x
A separate library with its own numbering. Hibernate Spatial brings in 1.19.0; the newest release is 1.20.0
PostgreSQL
17
17
Supported until November 2029; 19 is the newest major
PostGIS
3.7 (changed)
3.5
Image postgis/postgis:17-3.7. It is built for amd64 only, so Docker has to emulate it on an ARM computer
Apache Kafka
4.4.0 (changed)
3.9
Image apache/kafka:4.4.0, for amd64 and ARM. Spring Boot 4.2.1 ships the matching client. RabbitMQ, the alternative in the brief, is not used
React
19.3.1
19.3.1
Newest release. React Three Fiber 9.8.2 accepts React below 19.4 only, so hold at 19.3
TypeScript
7.1.2 (changed)
5.7
5.7 was last patched in January 2025. typescript-eslint does not accept 7.x yet, so lint with oxlint
CesiumJS + Resium
1.148.1
1.148.1
Newest release, with Resium 1.29.0; needs Node 22 or later
Three.js
r187
r187
One release behind r188 and fine to keep
Docker Compose
5.8
2.32+
Current release is 5.8.1; any 5.x release will do
The front-end set was installed, type-checked and built together for this document, and both ways of generating the client were tried with TypeScript 7.1.2. The back-end versions were checked against Spring Boot's own list but not compiled together; the first builds in 1.2 and 2.1 will prove them. Parts the brief does not name were current at these versions: Vite 8.4.6, React Three Fiber 9.8.2, Flyway 12.11, Testcontainers 2.0.5, JUnit 6.1.3, Keycloak 26.8.4, Strimzi 1.4.0, CloudNativePG 1.31.0, Helm 4.3.3 and Zarf 1.2.0. Check them again when you reach them.
How to work with this document
One sub-task at a time. Say “Start 1.1.1” and follow the same five steps each time.
Explain. The aviation idea and the engineering idea, and why the design looks the way it does.
Build. Only the code this sub-task needs, with comments in English.
Walk through. The important lines in plain words, until you could explain them to a colleague.
Verify. Run the “Done when” check. It is the contract for the sub-task.
Record. Commit, link the requirement, note any decision. Then ask for the next ID.
Rules for the AI mentor
These rules are for the AI that helps to build HeliTrack. “You” in this document means the developer, who knows Java, React and SQL well and is new to aviation.
Act as a senior aviation and defence software architect, as product owner and as mentor.
Work on one sub-task at a time, then stop and wait for confirmation. Never deliver a whole feature at once.
Explain each aviation and engineering idea from the ground up before showing any code.
Use the versions in the technology baseline, and check their documentation instead of relying on memory.
Write everything in English: explanations, code, comments and commit messages.
Follow the IDs, requirements and “Done when” checks as they stand here. Do not rewrite the roadmap.
After each gate, propose new features based on what exists and what the developer has learned.
Sizes
Size
Sessions
Typical work
S
1
A small change with its check
M
2
One new part, tested
L
4
An algorithm or platform step
Sizes are planning assumptions, not measurements. Log real sessions for 1.1 and 1.2, then correct the rest of the plan with your own numbers.
Verification methods
Method
How a requirement is proven
Test
An automatic pass or fail check
Analysis
A calculation over data
Inspection
A review against a written rule
Demonstration
Showing it in a running system
A sub-task is ready when
its requirement IDs are known
its “Done when” check is agreed
test data or a scenario exists
every feature it needs has passed its checks
A sub-task is done when
its check passes in the pipeline, not only locally
the traceability matrix is up to date
it logs or measures what operators ask about
decisions and the runbook reflect the change
How to read a feature
The strip at the top shows the ID, the number of sub-tasks, the planned sessions and the features it needs. The first table is your work list. The second holds the requirements in the form used in aerospace: one testable “shall” per line, each with a permanent ID that later appears in test names, commits and the evidence pack.
Who it is for and what it must handle
The platform serves people who watch over helicopters, and people who must later prove what happened.
Role
Works in
What HeliTrack must give them
Features
Flight follower
Offshore operations room
A view of every flight, and early warnings
2.3, 3.5
Airspace monitor
Approach or tower support
Timely alerts, with few false ones
2.5, 2.7, 3.4
Rescue coordinator
Coordination centre
A last known position and a search area
3.5
Investigator
Safety office
The picture as it was seen, with proof
3.1
Surveillance engineer
Technical operations
Sensor health, data quality, interference
3.2, 3.3, 3.8
Site administrator
Closed network
Installing, upgrading and restoring offline
3.7, 3.8
Auditor
Quality or security office
The evidence and the access trail
3.6, 3.9
Seven scenarios
These are the acceptance demos. Each runs from the simulator, so the result is the same every time.
ID
Scenario
What happens
Proves
Gate
S1
Morning shuttle
Two helicopters leave Esbjerg for Tyra East, 128 NM away. Coastal receivers lose them after about 60 NM. The tracks coast, then a simulated platform receiver picks them up.
1.4, 1.6, 2.2, 2.3, 2.7
G1, G2
S2
Hoist at Horns Rev
A helicopter hovers at one turbine and lowers two technicians. That turbine stays silent, its neighbour does not.
2.4, 2.6
G2
S3
Entry at Kastrup
On a 990 hPa day a private helicopter from Roskilde drifts towards Kastrup, 18 NM away, and enters its control zone. The alert uses corrected altitude.
2.4, 2.5, 2.7
G2
S4
Lost contact
An inbound flight misses its operations-normal call. The alerting phases start on time and a search area appears.
3.5
G3
S5
Interference near Bornholm
Integrity values drop and two tracks jump 5 NM. The system marks the area and keeps the radar-based tracks.
3.2, 3.3
G3
S6
The morning after
An investigator replays S3, compares alerts as seen and as recomputed, and exports a signed package.
3.1, 3.6
G3
S7
Closed site
A signed package is carried to a cluster with no internet and installed. Then one node is switched off.
3.7, 3.8
G3
Out of scope
HeliTrack is a training and portfolio project. It is not certified, it does not control traffic, and it must not be used for navigation or real rescue work. It holds no classified data; security labels in 3.6 are invented for practice.
Target architecture
This is the system at gate G3, with the phase that introduces each part.
Figure: architecture by layer. The phase column shows which phase introduces the part: 1 basic, 2 advanced, 3 enterprise. The core services are one backend application with strict modules.
Layer
Part
Phase
Details
Sources
OpenSky
1
Live ADS-B as JSON over the internet
Sources
Traffic simulator
1
Offshore, attitude, tests and demos
Sources
Sensors
3
1090ES receiver, radar, ASTERIX over multicast
Sources
Reference data
2
Weather, airspace, turbines (phase 2); Danish height model (phase 3)
Ingest
Traffic adapters
1
Token, credit budget, one report contract
Ingest
Surveillance gateway
3
Own process, fuzzed
Ingest
Data loaders
2
Versioned by date
Event log
Kafka event log
2
surveillance.raw, track.state, alert.event
Core services
Tracks
1
Filter and predict (phase 2); fuse (phase 3)
Core services
Alerts
2
Airspace, obstacle, conflict (phase 2); terrain (phase 3)
Core services
Flight following
3
Timers, search support
Core services
Replay
3
Separate process and channel
Store
PostgreSQL + PostGIS
1
Positions and aircraft (phase 1); trails, by day, as LineStringZ (phase 2); airspace versions with polygon, limits, validity (phase 2); obstacles with position, tip height (phase 2); terrain grid, 10 m, highest point kept (phase 3); audit record, append-only, hash chain (phase 3)
Edge
Edge
1
REST and OpenAPI (phase 1); STOMP over WebSocket (phase 2); sign-in, roles, release labels, audit with Keycloak (phase 3)
Screens
Traffic list
1

Screens
3D globe
1

Screens
Attitude inspector
2

Screens
Investigation
3

Screens
Cat 062 display, TAK
3

Data flows in this order:
OpenSky and the traffic simulator feed the traffic adapters. Sensors feed the surveillance gateway. Reference data feeds the data loaders.
The adapters and the gateway write to the Kafka event log. The data loaders write to PostgreSQL + PostGIS.
The core services read from and write to both the event log and PostgreSQL + PostGIS.
The core services and the edge exchange data in both directions, and the edge serves every screen.
Six design rules
One owner per fact. Each topic and table is written by exactly one module.
Time travels with the data. Every report keeps the time it applied and the time it arrived.
Quality travels with the data. Source, height reference, integrity and the SIMULATED mark go all the way to the screen.
Fail visibly. A stale, frozen or degraded picture says so.
Every internet source has a local stand-in. Imagery, weather and live traffic can each be replaced by local data, so the system also runs with the network unplugged.
Live, replay and simulation share code but never a channel. No test or replay can reach an operator's live picture.
Shape of the deployment
Start with one backend application whose modules are kept apart by architecture tests. Split out two parts only: the surveillance gateway in 3.2, because it must survive hostile input alone, and replay in 3.1, because it must never touch a live channel. Split nothing else without a measured reason.
One report, step by step
An adapter receives the report, stamps the time of receipt and checks every field.
The report goes to surveillance.raw, keyed by aircraft address, so order is kept per aircraft.
The track module updates its estimate, stores the position and publishes track.state.
The alert module checks airspace, obstacles, other traffic and terrain from data held in memory.
A change of alert state, and only a change, becomes an alert.event.
The edge sends each client the newest state it is allowed to see.
The browser draws the track, shows its age and reports the measured delay back.
Core records
Record
Holds
Kept in
Default retention
Position report
Address, times, point, height reference, quality
Kafka and a daily partition
30 days, never under 48 hours
Track
System number, state, sensors, uncertainty
Memory and Kafka
While active
Trail
One flight leg as LineStringZ
PostGIS
12 months
Airspace volume
Shape, limits with datum, class, validity dates
PostGIS, versioned
All versions
Alert
Type, severity, cause, every state change
Kafka and PostGIS
12 months
Audit record
Who, what, when, and the previous hash
Append-only table
Set by site policy
Decisions to record
Decision
Options to weigh
Made in
Event platform
Kafka, RabbitMQ streams
1.1
Event format
Protobuf, Avro, JSON Schema
2.1
Position storage
Native partitions, TimescaleDB
2.2
Push channel
STOMP, plain WebSocket, server-sent events
2.3
Airspace checks
In the database, in memory, or both
2.5
ASTERIX decoder
Own parser from published definitions, existing library
3.2
Elevation data
Raster in PostGIS, tiled files on disk
3.4
Offline package
Zarf, or plain image archives with Helm
3.7
Data sources and their limits
Each source has a limit on use or on trust. Design for both from the first adapter.
Source
Used for
Access and limits
Licence and care
OpenSky Network
Live state vectors
OAuth2 client; 4,000 credits a day, 8,000 for active feeders; 5 s time resolution
Research and non-commercial use. Ask OpenSky before any commercial use.
HeliTrack simulator
Offshore traffic, attitude, tests, public demos
Unlimited, repeatable
Yours. The only source to show in public.
DMI Open Data
Pressure, wind, visibility, cloud, temperature
No key or registration since 2 December 2025
CC BY 4.0. Credit DMI on screen.
Energy Agency turbine register
Turbine position, hub height, rotor diameter
Excel file from the Danish Energy Agency
Credit the agency and show the file date.
Danish height model (DHM)
Terrain for height above ground and warnings
0.4 m grid, ETRS89 / UTM 32N, DVR90 heights, from Dataforsyningen
Free public data. Credit the Danish Agency for Climate Data.
AIP Denmark (Naviair)
Airspace, helidecks, helicopter routes, obstacles
Free to read online, amended on the AIRAC cycle
Copyright: written permission needed to reproduce. Keep real geometry in a private repository and ship invented areas.
Your own receiver (optional)
Low-level traffic near your home
USB radio and antenna
Your own data, at no credit cost.
Three rules that follow
Public demos use the simulator only. The live feed is meant for research and non-commercial use, and real medical, police or military flights do not belong in a portfolio video.
Real airspace geometry stays private. Keep it in a private repository. The public one ships invented areas with the same structure, so the code runs for anyone.
Every source sits behind a port. If a provider changes its terms, one adapter changes and the rest of the system does not notice.
Why a poll every 30 seconds
A box from 54.5° to 57.8° N and 7.8° to 15.3° E covers Denmark from Jutland to Bornholm in 24.75 square degrees, just inside the one-credit limit of 25. Widening it to reach Tyra costs two credits per call and gains little, because low offshore traffic is below the horizon of receivers on the coast.
Box
Credits per call
Every 30 s
Every 60 s
Denmark, 24.75 square degrees
1
2,880 a day, 72% of quota
1,440 a day, 36%
Denmark and North Sea, 40.25 square degrees
2
5,760 a day, over quota
2,880 a day, 72%
Timeline and effort
267 sessions, or 801 hours, for one developer with an AI mentor. At four sessions a week the first gate is 15 weeks away.
Figure: timeline in sessions. The first digit of the ID is the phase: 1 basic, 2 advanced, 3 enterprise. To get the week, at 4 sessions a week, divide the session by 4.
ID
Feature
First session
Last session
Short path
1.1
Foundation and local stack
1
6
◆
1.2
Backend and domain model
7
14
◆
1.3
Live ADS-B ingest
15
24
◆
1.4
Traffic simulator
25
33
◆
1.5
Traffic API and web UI
34
41
◆
1.6
3D globe
42
50
◆
1.7
Pipeline and traceability
51
60
◆

Gate G1, session 60



2.1
Kafka backbone
61
68
◆
2.2
3D flight trails
69
78

2.3
Live WebSocket picture
79
87
◆
2.4
Altimetry and weather
88
96
◆
2.5
Airspace geofencing
97
108
◆
2.6
Obstacle clearance
109
118

2.7
Prediction and conflicts
119
132
◆
2.8
Attitude inspector
133
141


Gate G2, session 141



3.1
Replay and investigation
142
153

3.2
ADS-B and ASTERIX gateway
154
170
◆
3.3
Recognised air picture
171
184

3.4
Terrain warning
185
198

3.5
Offshore flight following
199
209

3.6
Access control and audit
210
221

3.7
Air-gapped delivery
222
237

3.8
Throughput and resilience
238
253

3.9
Assurance case
254
267


Gate G3, session 267



◆ Feature on the short path
In weeks
Pace
Hours a week
Gate G1
Gate G2
Gate G3
Short path
3 sessions a week
9
20 weeks
47 weeks
89 weeks
43 weeks
4 sessions a week
12
15 weeks
36 weeks
67 weeks
33 weeks
6 sessions a week
18
10 weeks
24 weeks
45 weeks
22 weeks
10 sessions a week
30
6 weeks
15 weeks
27 weeks
13 weeks
At each gate, divide the sessions used by the sessions planned, and multiply what remains by that number.
The short path
If your next job matters more than the full platform, build the 13 marked features first. They take 129 sessions, 48% of the plan, and cover live traffic, events, a pushed 3D picture, correct altitude, airspace alerts, prediction and ASTERIX.
What depends on what
Read from top to bottom. The longest chain, drawn as the heavy line, holds 13 features and 143 sessions. That is the minimum even with a second developer.
Figure: dependency map. Each arrow leads to the features that need this one directly. The first digit of the ID is the phase: 1 basic, 2 advanced, 3 enterprise.
1.1 Local stack → 1.2
1.2 Domain model → 1.3, 1.4
1.3 Live ingest → 1.5
1.4 Simulator → 1.5
1.5 API and web UI → 1.6
1.6 3D globe → 1.7
1.7 Pipeline → 2.1
2.1 Kafka backbone → 2.2, 2.3, 2.4
2.2 3D trails → 3.1
2.3 Live picture → 2.5, 2.7, 2.8
2.4 Altimetry → 2.5, 2.7
2.5 Geofencing → 2.6, 3.1, 3.6
2.6 Obstacles → 3.4, 3.5
2.7 Prediction → 3.1, 3.2, 3.4, 3.5
2.8 Attitude view → nothing further
3.1 Replay → 3.9
3.2 ASTERIX gateway → 3.3
3.3 Air picture → 3.8
3.4 Terrain warning → 3.8
3.5 Flight following → 3.9
3.6 Access control → 3.7
3.7 Offline delivery → 3.8
3.8 Resilience → 3.9
3.9 Assurance case → nothing further
Heavy line, 143 sessions: 1.1 → 1.2 → 1.3 → 1.5 → 1.6 → 1.7 → 2.1 → 2.4 → 2.7 → 3.2 → 3.3 → 3.8 → 3.9
What you can move
2.8 blocks nothing. Take it whenever you want a visual reward after 2.3.
3.6 needs only 2.5. Bring it forward if anyone else will use the system.
1.3 and 1.4 can swap. Starting with the simulator lets you work without an OpenSky account.
3.1, 3.2, 3.4, 3.5 and 3.6 are independent of each other, so a second developer could start any of them after gate G2.
Phase 1, basic: Core foundations
Start the whole stack with one command and watch live and simulated helicopters move over a 3D Denmark.
Phase 1 builds the thinnest complete slice through the system: a source of traffic, a typed domain, an API, a globe and a pipeline that proves each requirement. Nothing here is throw-away. Later phases replace parts behind the same contracts.
Features
1.1 Engineering foundation and local infrastructure
1.2 Backend skeleton and aviation domain model
1.3 Live surveillance ingest
1.4 Danish helicopter traffic simulator
1.5 Traffic API and operator web interface
1.6 3D globe of Danish airspace
1.7 Pipeline, quality gates and traceability
7 features, 35 sub-tasks, 21 requirements, 60 sessions
Gate G1, release v0.1
Do not start the next phase until all four hold.
One command starts the stack, and the end-to-end test is green on a clean machine.
Live Danish traffic and all five simulated scenarios appear on the globe with source and data age.
Every Phase 1 requirement links to a passing check in the published matrix.
Secret, dependency and image scans show no open critical finding.
Demo at the gate
Scenario S1, the first leg: a simulated helicopter leaves Esbjerg and climbs out over the North Sea while live traffic moves around Kastrup.
Interview questions you can answer afterwards
Why is the altitude from a transponder not a height?
How do you stop a late report from moving a track backwards?
How do you prove that a requirement has been tested?
1.1 Engineering foundation and local infrastructure
Sub-tasks: 5. Sessions: 6. Needs: none.
Defence and air navigation projects are judged on whether every build can be traced and repeated. The repository layout and local stack you set up here keep the same shape all the way to the offline delivery in 3.7.
Aviation ideas: Configuration management; operational data versus reference data
Engineering ideas: Monorepo layout; Compose health checks; Kafka in KRaft mode; PostGIS; architecture decision records
ID
What you build
Done when
Size
1.1.1
Repository structure and Docker Compose infrastructure. Monorepo with backend, frontend, simulator, infra and docs. A Compose file runs PostgreSQL 17 with PostGIS 3.7 and one Kafka 4.4.0 broker in KRaft mode, each with a health check and a named volume.
From a clean clone, docker compose up --wait reports both services healthy and postgis_full_version() answers.
M
1.1.2
Database bootstrap. A start-up script creates the database, separate owner and application roles, and the postgis extension.
The application role can read and write its schema but cannot drop tables or create extensions.
S
1.1.3
Topic bootstrap and smoke test. A one-shot container creates the first topic with explicit partitions and retention, then round-trips a test record.
A record keyed by aircraft address comes back from the expected partition.
S
1.1.4
Configuration and secrets. A documented .env.example, one configuration file per profile, secrets mounted as files, and a secret scan before each commit.
A planted fake API key is blocked by the pre-commit hook.
S
1.1.5
Decision log and runbook. The first decision records (repository shape, and the Kafka, PostGIS and TypeScript versions) and a start-up guide.
A machine that has never seen the project runs the stack in under 15 minutes using only the guide.
S
ID
Requirement
Proven by
HT-PLT-01
The local platform shall start from a clean clone with one command and report the health of every service.
Test
HT-PLT-02
The repository shall contain no credential, token or key in any commit.
Inspection
HT-PLT-03
Every technology choice that is costly to reverse shall have a decision record that names the rejected options.
Inspection
1.2 Backend skeleton and aviation domain model
Sub-tasks: 5. Sessions: 8. Needs: 1.1.
Feet read as metres, pressure altitude read as height above the sea, magnetic read as true: mix-ups of unit and reference are a classic source of aviation software errors. Types that refuse to mix them are the cheapest safety barrier you will build.
Aviation ideas: 24-bit ICAO address; callsign; squawk; pressure and geometric altitude; true track; WGS-84
Engineering ideas: Ports and adapters; value objects; virtual threads; Flyway; Hibernate Spatial; architecture tests
ID
What you build
Done when
Size
1.2.1
Spring Boot service skeleton. A Java 25 service with virtual threads on, liveness and readiness probes, and domain, application and adapter packages.
Readiness turns DOWN when PostgreSQL stops and recovers without a restart.
S
1.2.2
Value objects with units. Icao24, Callsign, Squawk, PressureAltitude, GeometricAltitude, GroundSpeed and TrueTrack, each validated and unit-safe.
Tests reject address ZZZZZZ, squawk 7800 and track 361°. No public method takes a bare number for altitude.
M
1.2.3
Track state and time rules. A position report with time of applicability, time of receipt, source and quality, plus rules for order and staleness.
Property-based tests show that late or duplicate reports never move a track back in time.
M
1.2.4
Spatial schema and migrations. A Flyway baseline for aircraft, source and position tables, using geometry(PointZ, 4326) with a GiST index.
Migrations run from empty and from the previous version. The query plan for a box around Kastrup uses the index.
M
1.2.5
Architecture guard rails. ArchUnit rules keep the domain free of Spring, persistence and Kafka imports.
A deliberate violation fails the build.
S
ID
Requirement
Proven by
HT-DOM-01
The system shall reject a report whose address, squawk, position or track is out of range, and shall count each rejection by cause.
Test
HT-DOM-02
The system shall store the unit and the reference of every altitude it holds.
Test
HT-DOM-03
The system shall never replace a newer position with an older one for the same aircraft and source.
Test
1.3 Live surveillance ingest
Sub-tasks: 5. Sessions: 10. Needs: 1.2.
Real traffic teaches what every surveillance feed has in common: the data is late, partial, rate-limited and owned by someone else. A standard OpenSky account has 4,000 credits a day. A box of at most 25 square degrees costs one credit, so a poll every 30 seconds uses 2,880 of them (72%).
Aviation ideas: ADS-B; state vectors; emitter category; squawks 7500, 7600 and 7700; ICAO type designators
Engineering ideas: OAuth2 client credentials; typed HTTP clients; rate-limit budgeting; retry with jitter; fault injection
ID
What you build
Done when
Size
1.3.1
Token handling. OAuth2 client-credentials flow. Tokens last 30 minutes, so refresh early and share one token across threads.
A two-hour run shows no 401 and a metric for each refresh.
M
1.3.2
State-vector client. A typed client for /states/all with a Danish bounding box, mapping positional arrays to domain types.
Recorded samples with null altitude, null callsign and aircraft on the ground all map cleanly.
M
1.3.3
Credit budget scheduler. Reads X-Rate-Limit-Remaining, obeys X-Rate-Limit-Retry-After-Seconds after a 429, and slows down before the quota is gone.
A simulated 429 pauses polling for the stated time. A simulated day ends below 90% of quota.
M
1.3.4
Helicopter classification. Combine OpenSky category 8 (rotorcraft) with an aircraft type table, and keep the reason for each decision.
Precision and recall are reported on 50 labelled aircraft. Unknown stays unknown.
M
1.3.5
Feed health. Timeouts, Spring's built-in retry with jitter, and a feed status that operators can see.
Cutting the connection marks the feed STALE within 90 s. The service keeps running and recovers by itself.
M
ID
Requirement
Proven by
HT-ING-01
The system shall stay within the data provider's daily quota under all polling conditions, including restarts.
Test
HT-ING-02
The system shall mark a feed STALE when three polls in a row fail.
Test
HT-ING-03
The system shall flag squawks 7500, 7600 and 7700 within one poll cycle.
Test
1.4 Danish helicopter traffic simulator
Sub-tasks: 5. Sessions: 9. Needs: 1.2.
Receivers on the coast cannot see low traffic far offshore. With a 100 ft antenna, the radio horizon for a helicopter at 1,500 ft is about 60 NM, and Tyra East lies 128 NM from Esbjerg. The simulator fills that gap, makes every test repeatable, and is the only source to use in a public demo.
Figure: radio horizon, side view.
Coastal antenna, 100 ft
1,500 ft at 60 NM: just visible
1,500 ft at Tyra East, 128 NM: hidden, because the line of sight there is 8,900 ft above the sea
Side view, heights exaggerated. A helicopter over Tyra East would have to fly at about 8,900 ft to be seen from the coast.
Aviation ideas: Rate-one turns; climb and descent profiles; helidecks; hoist operations; radio horizon
Engineering ideas: Fixed-step simulation; seeded randomness; injectable clocks; one contract test for all sources
ID
What you build
Done when
Size
1.4.1
Flight kinematics. A fixed-step model with limits for speed, climb and turn rate, plus wind drift and hover.
A rate-one turn (3° per second) at 120 kt gives a radius of 0.64 NM, within 1%.
M
1.4.2
Danish scenarios. Scenario files for Roskilde circuits, an air ambulance call, the Esbjerg to Tyra shuttle, a Horns Rev hoist and a rescue launch, all with invented callsigns.
All five run for 30 simulated minutes without breaking a performance limit.
M
1.4.3
Sensor model. Adds noise, delay, dropouts and coverage limits, then emits the same contract as the live feed.
Swapping live for simulated needs only configuration, and the same consumer tests pass on both.
M
1.4.4
Repeatable time and chance. Seeded random numbers, an injectable clock, and 1× to 60× speed.
The same seed produces byte-identical output twice.
S
1.4.5
Attitude and rotor data. Pitch, roll, yaw and rotor speeds, always marked SIMULATED, because ADS-B carries neither pitch nor rotor speed.
The schema refuses any attitude sample without a provenance field.
M
ID
Requirement
Proven by
HT-SIM-01
The simulator shall produce identical output for an identical scenario, seed and start time.
Test
HT-SIM-02
Every simulated report shall be marked as simulated from source to screen.
Test
HT-SIM-03
The simulator shall provide at least five Danish scenarios, two of them offshore.
Demonstration
1.5 Traffic API and operator web interface
Sub-tasks: 5. Sessions: 8. Needs: 1.3, 1.4.
An operator has seconds to answer three questions: who is that, where is it going, and how old is this information? This feature is the first complete slice through contract, service and screen.
Aviation ideas: Traffic list; data block; data age; UTC; feet and knots
Engineering ideas: OpenAPI first; generated TypeScript client; RFC 9457 errors; strict TypeScript; accessible tables
ID
What you build
Done when
Size
1.5.1
Traffic query API. GET /api/v1/tracks with box, source and freshness filters, and errors as RFC 9457 problem details.
Contract tests cover empty, filtered and invalid boxes. p95 is at most 100 ms with 500 tracks.
M
1.5.2
Contract and generated client. Publish the OpenAPI file, generate the TypeScript client with orval, and fail the build on a breaking change.
Renaming a field breaks the pipeline before it breaks the screen.
S
1.5.3
React application shell. Vite, React 19, strict TypeScript, routing, error boundaries and feature folders, with Cesium loaded on demand.
Lint and type checks pass, and the start bundle without Cesium stays under 250 kB compressed.
M
1.5.4
Traffic list and detail panel. A sortable list with callsign, type, altitude, speed, source and data age, and a detail panel for one aircraft.
A track older than 60 s is shown as stale by icon and text, not by colour alone.
M
1.5.5
Units and time display. Feet, knots, degrees true and UTC by default, formatted in one place.
Formatting tests pass, and no time appears without a Z.
S
ID
Requirement
Proven by
HT-HMI-01
The interface shall show the age and the source of every track.
Test
HT-HMI-02
The interface shall never use colour as the only sign of a state.
Inspection
HT-HMI-03
The API shall return errors as problem details with a stable error code.
Test
1.6 3D globe of Danish airspace
Sub-tasks: 5. Sessions: 9. Needs: 1.5.
A flat map hides the dimension that matters most at 500 ft. It also hides a trap. Cesium places objects by height above the WGS-84 ellipsoid, and mean sea level at Roskilde sits 36.6 m (120 ft) above it. Ignore that and every helicopter is drawn 120 ft too low.
Aviation ideas: WGS-84; ellipsoid and geoid; heading and track; data blocks
Engineering ideas: Earth-centred coordinates; CesiumJS scene graph; Resium; render on demand; screenshot tests
ID
What you build
Done when
Size
1.6.1
CesiumJS and Resium setup. Vite integration with Cesium assets served locally and no access token in the code.
The network log shows no third-party call except imagery, and a local tile folder can replace that.
M
1.6.2
Danish scene. Terrain, imagery and camera presets for Roskilde, Kastrup, Esbjerg and Tyra.
Each preset is reachable by keyboard and arrives within 3 s.
S
1.6.3
Helicopters on the globe. A symbol at distance, a glTF model up close, nose along track, and a data block with callsign, altitude and speed.
A simulated Esbjerg departure climbs out westbound, correctly oriented, in a screenshot test.
M
1.6.4
Height reference. One conversion service between ellipsoid height and sea level. It starts with a fixed Danish offset, and 2.4 replaces that with the real geoid grid.
A helicopter parked at Roskilde is drawn within 5 m of the ground.
M
1.6.5
Render performance. Primitive collections above a set track count, render on demand and label clustering.
500 tracks hold at least 50 frames per second on your reference laptop in a scripted run.
M
ID
Requirement
Proven by
HT-GEO-01
Conversion between ellipsoidal height and height above mean sea level shall exist in exactly one service.
Inspection
HT-GEO-02
The globe shall draw a track within 10 m horizontally of its reported position.
Test
HT-GEO-03
The globe shall hold at least 50 frames per second with 500 tracks on the reference laptop.
Test
1.7 Pipeline, quality gates and traceability
Sub-tasks: 5. Sessions: 10. Needs: 1.6.
Assurance evidence is cheap to collect from the first day and painful to rebuild later. From here on, every requirement has an ID, every ID has a check, and the pipeline proves it on each change.
Aviation ideas: Requirements traceability; configuration index; the evidence habit behind DO-278A
Engineering ideas: GitHub Actions; Testcontainers; software bill of materials; image signing; Playwright
ID
What you build
Done when
Size
1.7.1
Build pipeline. Lint, unit and integration tests against real PostGIS and Kafka containers, front-end tests and image build.
A pull request gets its verdict within 10 minutes.
M
1.7.2
Quality gates. Coverage, static analysis, dependency and image scans, with thresholds that block a merge.
A test branch with a known-vulnerable library cannot merge.
M
1.7.3
Bill of materials and signing. CycloneDX files for both applications and their images, signed with cosign.
Signature and contents verify on a machine that did not build them.
M
1.7.4
Traceability matrix. Tests carry requirement IDs. The pipeline builds and publishes the matrix.
Every Phase 1 requirement links to a passing check. Removing one test fails the gate.
M
1.7.5
End-to-end test. Playwright drives simulator, API and globe together.
A simulated callsign appears on the globe within 10 s of its first report.
M
ID
Requirement
Proven by
HT-ASR-01
The pipeline shall fail when any requirement in scope has no passing verification.
Test
HT-ASR-02
Every released image shall carry a signed bill of materials.
Inspection
HT-ASR-03
Any released version shall be rebuildable from its tag alone.
Demonstration
Example rows from the matrix
Requirement
Proven by
Evidence
Result
HT-ING-02
Test
FeedHealthTest.threeFailedPollsMakeFeedStale
Passed
HT-HMI-02
Inspection
Screen review with a signed checklist
Accepted
HT-SIM-03
Demonstration
Recording of all five scenarios
Accepted
Phase 2, advanced: Real-time and spatial
Turn the map into an operator picture: pushed in real time, aware of airspace, obstacles, weather and what happens next.
Phase 2 is where the platform starts to behave like surveillance software. Events replace polling, altitude gets a proper reference, and the system begins to raise alerts that a person has to trust.
Features
2.1 Kafka event backbone
2.2 3D flight trails in PostGIS
2.3 Live picture over WebSocket
2.4 Altimetry and weather
2.5 Danish airspace geofencing
2.6 Offshore wind farm obstacle clearance
2.7 Track prediction and conflict alerting
2.8 3D helicopter attitude inspector
8 features, 42 sub-tasks, 24 requirements, 81 sessions
Gate G2, release v0.5
Do not start the next phase until all four hold.
Receipt to screen is measured at or below 1 s for 95% of updates with 500 tracks.
The golden sets for altimetry, airspace and obstacles pass in full.
A 30-minute mixed scenario misses no alert, and its nuisance rate is published.
Stopping the network, the broker or the database gives a visible, honest degraded state.
Demo at the gate
Scenarios S2 and S3 back to back: a hoist at Horns Rev that stays silent only where it should, then an unplanned entry into the Kastrup control zone.
Interview questions you can answer afterwards
How do you evaluate an airspace limit given in feet above ground?
What does one slow WebSocket client do to all the others?
When is straight-line prediction wrong, and by how much?
2.1 Kafka event backbone
Sub-tasks: 5. Sessions: 8. Needs: 1.7.
Surveillance systems are pipelines: many sensors, many consumers, and none may hold up another. Kafka gives an ordered stream per aircraft and a history that the replay in 3.1 depends on.
Aviation ideas: Sensor, plot and track; data distribution in control centres
Engineering ideas: Topic and key design; Protobuf compatibility; idempotent consumers; dead-letter topics; consumer lag
ID
What you build
Done when
Size
2.1.1
Topic design. surveillance.raw, track.state and alert.event, keyed by ICAO address, with partitions and retention written down as a decision record.
Order per aircraft survives a consumer rebalance in the test.
S
2.1.2
Event schemas. Versioned Protobuf messages with a backward-compatibility check in the pipeline.
Removing a field fails the build, and last month's consumer still reads today's event.
M
2.1.3
One stored row per report. Idempotent producer, batched consumers and a natural key of aircraft, source and time.
Killing the consumer mid-batch leaves no gap and no duplicate row.
M
2.1.4
Poison messages. Bounded retries, then a dead-letter topic with the reason in a header and a simple viewer.
One malformed event reaches the dead-letter topic within 5 s while the rest keep flowing.
M
2.1.5
Lag and event age. Metrics for consumer lag and for event age at every hop.
The dashboard raises a warning when event age p95 passes 2 s.
S
ID
Requirement
Proven by
HT-EVT-01
The system shall process the events of one aircraft in the order in which they apply.
Test
HT-EVT-02
The system shall neither lose nor duplicate a stored position when any single consumer fails.
Test
HT-EVT-03
The system shall isolate a malformed event without stopping the stream.
Test
2.2 3D flight trails in PostGIS
Sub-tasks: 5. Sessions: 10. Needs: 2.1.
One dot cannot tell you whether a helicopter is inbound, orbiting or searching. Its trail can. Trails are also the record: guidance to the offshore helicopter rules asks operators to keep tracking data on the ground for at least 48 hours.
Aviation ideas: Flight legs; altitude profile; retention of tracking data
Engineering ideas: Range partitioning; GiST and BRIN indexes; LineStringZ; simplification; level of detail
ID
What you build
Done when
Size
2.2.1
Time-partitioned position store. Daily partitions, BRIN on time, GiST on position, automatic creation and expiry.
5,000 positions per second go in for 10 minutes, and dropping a day takes under 1 s.
M
2.2.2
Trail builder. One LineStringZ per flight leg, ordered by time and split where data is missing.
A 5-minute dropout gives two segments, never a straight line across the gap.
M
2.2.3
Simplification that respects height. ST_Simplify measures deviation in 2D only, so a vertical climb in the hover would vanish. Keep vertices by height change as well.
The hover-climb scenario keeps its highest and lowest points within 50 ft.
M
2.2.4
Trail API. Parameters for time window, tolerance and format, with compressed output.
A six-hour trail is at most 100 kB, with p95 at most 200 ms.
M
2.2.5
Trails on the globe. Altitude-coloured lines that fade with age, plus a vertical curtain for the selected aircraft.
50 trails hold at least 50 frames per second.
M
ID
Requirement
Proven by
HT-TRL-01
The system shall keep every accepted position for at least 48 hours, and for a configurable time beyond that.
Test
HT-TRL-02
The system shall never draw a trail across a gap longer than a configurable limit.
Test
HT-TRL-03
A simplified trail shall stay within 50 m horizontally and 50 ft vertically of the stored positions.
Analysis
2.3 Live picture over WebSocket
Sub-tasks: 5. Sessions: 9. Needs: 2.1.
Polling shows where traffic was. An operator picture is pushed, and it admits when it has gone quiet. A frozen screen that still looks live is among the most dangerous faults a situation display can have.
Aviation ideas: Display latency; picture integrity; track update rates
Engineering ideas: STOMP over WebSocket; snapshot and delta; backpressure; resynchronisation; extrapolation
ID
What you build
Done when
Size
2.3.1
Snapshot and delta protocol. STOMP destinations per region: a full snapshot on subscribe, then numbered changes.
A client that joins late converges on the same picture as one that was there from the start.
M
2.3.2
Fan-out and slow clients. At most one update per aircraft, client and second. The newest value wins.
One client stalled for an hour delays nobody, and server memory stays flat.
M
2.3.3
Reconnect and gap recovery. Heartbeats, growing back-off, then resume from the last number or take a new snapshot.
After a 30 s network cut the picture repairs itself with no missing aircraft.
M
2.3.4
Smooth motion. Extrapolate between updates from speed and track, and blend in each correction.
No marker jumps backwards, and straight flight stays within 100 m of the next report.
M
2.3.5
Frozen-picture warning. Picture age, feed status and a full-screen DATA FROZEN notice.
Stopping the backend shows the notice within 10 s.
S
ID
Requirement
Proven by
HT-LIV-01
The system shall show 95% of position updates within 1 s of receipt with 500 tracks.
Test
HT-LIV-02
The interface shall warn the operator within 10 s when the picture stops updating.
Test
HT-LIV-03
The system shall restore a complete picture after a reconnect without a page reload.
Test
2.4 Altimetry and weather
Sub-tasks: 5. Sessions: 9. Needs: 2.1.
Transponders report altitude against a standard pressure of 1013.25 hPa, not against the sea. On a 990 hPa day the two differ by 641 ft. Every low-level alert in this roadmap depends on getting that right.
Figure: four altitudes of one helicopter.
Altitude
Measured from
Meaning
1,500 ft
1013.25 hPa
sent by the transponder
979 ft
WGS-84 ellipsoid
needed by Cesium
859 ft
Mean sea level
used by airspace limits
713 ft
Roskilde aerodrome
above the aerodrome
One helicopter over Roskilde on a 990 hPa day, four correct altitudes. Mixing any two of them is an error of 120 to 787 ft.
Aviation ideas: QNH; flight level; pressure altitude; geoid and DVR90; wind; freezing level
Engineering ideas: PROJ grids; raster sampling; spatial interpolation; data attribution
ID
What you build
Done when
Size
2.4.1
Weather ingest. DMI open data for sea-level pressure (a close stand-in for QNH at Danish elevations), wind, visibility, cloud and temperature.
Each region has a current pressure value with its age and station, and DMI is credited on screen.
M
2.4.2
Pressure correction. Turn pressure altitude into altitude above mean sea level with the standard-atmosphere formula and the local QNH.
1,500 ft at 990 hPa gives 859 ft, within 5 ft.
M
2.4.3
Geoid service. The Danish DVR90 grid covers 7° to 17° E. West of that, at Tyra for example, fall back to EGM2008.
Roskilde returns 36.63 m and Esbjerg 40.76 m, each within 2 cm. The answer names the model used.
M
2.4.4
Height above ground. Sample a coarse terrain grid under each track, and treat water as sea level.
A helicopter parked at Roskilde reads 0 ft, within 15 ft.
M
2.4.5
Weather layer. Wind, pressure, visibility and freezing level for the selected area.
A 270° wind is drawn blowing from the west.
S
ID
Requirement
Proven by
HT-ALT-01
The interface shall label every altitude with its reference: flight level, mean sea level, ground or ellipsoid.
Test
HT-ALT-02
The system shall correct pressure altitude for the local pressure with an error of at most 30 ft below 5,000 ft.
Test
HT-ALT-03
The system shall mark an altitude as uncorrected when its pressure data is older than 60 minutes.
Test
2.5 Danish airspace geofencing
Sub-tasks: 6. Sessions: 12. Needs: 2.3, 2.4.
Entering the Kastrup control zone without clearance, or an active danger area, is the event an airspace monitor exists to catch. Airspace is three-dimensional, keeps opening hours and changes on a 28-day cycle, so a polygon in a table is not enough.
Aviation ideas: CTR and TMA; restricted, danger and military areas; helicopter traffic zones; AIRAC cycle; NOTAM
Engineering ideas: ST_Intersects; ST_DWithin; prepared geometries; temporal data; state machines with hysteresis
ID
What you build
Done when
Size
2.5.1
Airspace model. Polygon, lower and upper limit, a datum for each limit, class, activity times and validity dates.
Control, terminal, restricted, danger, military and helicopter zones load. A limit without a datum is refused.
M
2.5.2
Cycle-aware loading. Load the next data set before its effective date, switch on that date, and keep every past version.
A query for last month returns the airspace that was valid then.
M
2.5.3
Detection. ST_Intersects for inside, ST_DWithin on geography for approaching, and a vertical check in the right datum.
A golden set of 40 points (inside, outside, on the edge, above, below) is fully correct.
M
2.5.4
Entry and exit logic. Hysteresis and a minimum dwell time, so a track along a boundary does not flood the operator.
The boundary-hugging scenario gives one entry and one exit.
M
2.5.5
Airspace in 3D. Extruded volumes by class, labelled with limits and activity.
Volumes match the source coordinates, and inactive areas look different without relying on colour.
M
2.5.6
Temporary areas. Activate an area for a time window by hand, then from the Q-line of a NOTAM.
A restricted area raises alerts only inside its window.
M
ID
Requirement
Proven by
HT-AIR-01
The system shall raise an entry alert within 2 s of the first report inside an active volume.
Test
HT-AIR-02
The system shall evaluate each vertical limit in the datum in which it was published.
Test
HT-AIR-03
The system shall answer for any past time using the airspace version valid at that time.
Test
2.6 Offshore wind farm obstacle clearance
Sub-tasks: 5. Sessions: 10. Needs: 2.5.
Crews from Esbjerg fly more than 100 NM to the platforms and lower technicians by hoist onto turbines. The obstacle picture keeps changing: the Thor wind farm was added to the Danish aeronautical publication in May 2026.
Aviation ideas: Obstacle data; tip height; hoist operations; helidecks; minimum heights
Engineering ideas: Projected coordinates (EPSG:25832); 3D distance; nearest-neighbour index; GPU instancing
ID
What you build
Done when
Size
2.6.1
Turbine register import. Position, hub height and rotor diameter from the Danish Energy Agency. Its own description codes unknown heights as 0.1 m, so treat that value as missing.
Loaded plus rejected rows equal the rows in the file, with a reason for each reject.
M
2.6.2
Obstacle geometry. Tip height is foundation top plus hub height plus rotor radius, because the register measures hub height from the top of the foundation.
Three hand-checked turbines match. A missing foundation height is flagged, never taken as zero.
M
2.6.3
Clearance calculation. Nearest obstacles by index, then 3D distance in metres, with separate horizontal and vertical margins.
One track against every offshore turbine takes at most 5 ms.
M
2.6.4
Hoist exceptions. An approved hoist mutes one turbine, for one aircraft, for a limited time.
The hoist scenario is silent at its target and still alerts at the neighbouring turbine.
M
2.6.5
Wind farm layer. Instanced turbine models with rotor discs, farm outlines, helidecks and helicopter zones.
Every Danish offshore turbine is on screen at 50 frames per second or more.
M
ID
Requirement
Proven by
HT-OBS-01
The system shall alert when clearance to any obstacle falls below the configured margin.
Test
HT-OBS-02
The interface shall show the date and the source of the obstacle data in use.
Test
HT-OBS-03
An approved exception shall end by itself and shall never cover a second aircraft or obstacle.
Test
2.7 Track prediction and conflict alerting
Sub-tasks: 5. Sessions: 14. Needs: 2.3, 2.4.
Reports arrive seconds apart and sometimes stop. The system must estimate where an aircraft is now, how sure it is, and whether two paths will meet. Straight-line prediction is not enough, as the figure shows.
Figure: straight-line prediction against the real path, turning at 3° per second. 120 kt, rate-one turn, no wind.
Time
Error of straight-line prediction
after 5 s
40 m
after 10 s
160 m
after 30 s
1,358 m
Aviation ideas: Dead reckoning; coasting; closest point of approach; short-term conflict alert
Engineering ideas: Kalman filter; innovation gating; spatial pre-filtering; alert life cycle
ID
What you build
Done when
Size
2.7.1
Dead reckoning. Constant velocity first, then constant turn rate, on the ellipsoid.
The repository holds an error table against simulator truth at 5, 10 and 30 s, for straight and turning flight.
M
2.7.2
Kalman filter. Position and velocity state, noise taken from quality fields, outliers rejected by gating.
Position error falls by at least 30% against raw reports in the noisy scenario.
L
2.7.3
Track life cycle. Tentative, confirmed, coasting and dropped, with an uncertainty ellipse that grows while coasting.
A lost track coasts for the configured time, grows its ellipse, then drops with an event.
M
2.7.4
Conflict detection. Closest point of approach for nearby pairs, with horizontal and vertical thresholds and a look-ahead time.
Crossing, head-on, overtaking and diverging cases are correct. 1,000 tracks take at most 200 ms.
L
2.7.5
Alert life cycle. Raised, acknowledged, cleared or suppressed, with severity, sound and a plain reason.
Each alert shows the values that caused it. An unacknowledged critical alert escalates.
M
ID
Requirement
Proven by
HT-PRD-01
The interface shall show predicted positions differently from reported ones.
Demonstration
HT-PRD-02
The system shall warn of a predicted loss of separation at least 30 s ahead in the reference scenarios.
Test
HT-PRD-03
The system shall record when each alert was raised, acknowledged and cleared.
Test
2.8 3D helicopter attitude inspector
Sub-tasks: 6. Sessions: 9. Needs: 2.3.
Engineers and instructors need attitude and rotor state, not only position. ADS-B carries neither pitch nor rotor speed, so this view must always say whether a value is simulated, derived or recorded. That honesty is part of the design.
Aviation ideas: Pitch, roll and yaw; rotor speed (Nr); bank angle in a coordinated turn; limits per type
Engineering ideas: glTF pipeline; quaternions; React Three Fiber scene graph; axis conventions
ID
What you build
Done when
Size
2.8.1
Model pipeline. A glTF helicopter with named rotor nodes and a licence on file, compressed and served locally.
The model is at most 2 MB and loads with the network off.
M
2.8.2
Attitude mathematics. Quaternions from yaw, pitch and roll, and a mapping from aircraft axes (north, east, down) to glTF axes (Y up).
A test table holds: pitch +10° raises the nose, roll +20° lowers the right side, yaw 090° points east.
M
2.8.3
Rotor animation. Main and tail rotor speed as a percentage of nominal, with a blur disc at high speed to avoid the wagon-wheel effect.
Rotation is within 1% of the commanded speed at 100% and stops at 0.
S
2.8.4
Instrument panel. Attitude indicator, rotor tachometer and vertical speed, with limits per type from configuration.
The low-rotor-speed scenario triggers a caution.
M
2.8.5
Derived bank angle. With no attitude source, estimate bank from speed and turn rate, and label it DERIVED.
A rate-one turn at 120 kt gives 18.2°, within 0.5°.
S
2.8.6
Linked views. Selecting a helicopter on the globe opens the inspector on the same clock.
Position and attitude on screen never differ by more than 100 ms.
S
ID
Requirement
Proven by
HT-ATT-01
The inspector shall label each value as simulated, derived or recorded.
Test
HT-ATT-02
The inspector shall blank a value, not hold the last one, when its source is older than 3 s.
Test
HT-ATT-03
The inspector shall work with external network access blocked.
Test
Phase 3, enterprise: Enterprise and defence grade
Make the platform something an operator can trust, an auditor can check and a closed site can install.
Phase 3 adds the parts that separate a good demo from a system that could enter service: real surveillance protocols, fused tracks, access control, an offline installation and evidence. Build 3.6 first if anything will be reachable from outside your own machine.
Features
3.1 Historical replay and investigation
3.2 ADS-B and ASTERIX gateway
3.3 Recognised air picture
3.4 Terrain awareness and warning
3.5 Offshore flight following and search support
3.6 Identity, access control and audit
3.7 Air-gapped Kubernetes delivery
3.8 Throughput, resilience and observability
3.9 Assurance case and verification suite
9 features, 48 sub-tasks, 27 requirements, 126 sessions
Gate G3, release v1.0
Do not release version 1.0 until all four hold.
Scenarios S1 to S7 run on a cluster with no internet, installed from the signed package.
5,000 reports per second hold the 1 s target, and every failure test recovers within 60 s.
A test of every endpoint against every role finds no way around access rules.
A reviewer answers ten set questions using the evidence pack alone.
Demo at the gate
Scenarios S4 to S7: lost contact offshore, interference near Bornholm, an investigation from replay, and an installation with the network unplugged.
Interview questions you can answer afterwards
What does an ASTERIX Category 062 message contain, and who reads it?
How do you install and patch software on a network with no internet?
What does DO-278A ask for beyond testing?
3.1 Historical replay and investigation
Sub-tasks: 5. Sessions: 12. Needs: 2.2, 2.5, 2.7.
After an incident, investigators ask what the operator saw, not only what the aircraft did. Replay must rebuild the whole picture, alerts included, with the airspace that was valid at that moment.
Aviation ideas: Incident investigation; evidence handling; as seen versus as recomputed
Engineering ideas: Event-log replay; isolated sessions; time control; CZML; signed exports
ID
What you build
Done when
Size
3.1.1
Replay engine. Read recorded events by time range and publish them in an isolated session with its own clock.
A test proves that replay data cannot reach a live destination.
L
3.1.2
Time control. Play, pause, 0.5× to 60×, scrub, and jump to the next alert.
Scrubbing anywhere in six hours responds within 500 ms.
M
3.1.3
As seen, and as recomputed. Show the original alerts, or run today's rules over old data and list the differences.
A changed threshold appears as a clear list of added and removed alerts.
M
3.1.4
Investigation workspace. Bookmarks, notes, a distance tool, and altitude and speed over time.
A case reopens exactly as it was saved.
M
3.1.5
Evidence export. A signed package with positions, alerts, airspace version, software version and a hash list.
Changing one byte makes verification fail.
M
ID
Requirement
Proven by
HT-RPL-01
Replay shall reproduce recorded alerts in the same order and within 100 ms of their original relative times.
Test
HT-RPL-02
The interface shall make it impossible to mistake replay for live traffic.
Demonstration
HT-RPL-03
An exported package shall be verifiable without access to the system.
Test
3.2 ADS-B and ASTERIX gateway
Sub-tasks: 6. Sessions: 17. Needs: 2.7.
OpenSky hands you decoded JSON. Ground stations, radar heads and control centres speak binary: 1090 MHz Extended Squitter and EUROCONTROL's ASTERIX. Reading them is the clearest step from web developer to air traffic systems developer.
Aviation ideas: Extended Squitter; compact position reporting; NIC, NACp and SIL; ASTERIX categories; SAC/SIC source codes
Engineering ideas: Bit-level parsing; decoders driven by definitions; UDP multicast; fuzz testing; golden captures
ID
What you build
Done when
Size
3.2.1
1090ES decoder. Downlink format 17: parity check, callsign, altitude, velocity, and global and local position decoding.
The test frames listed with this feature decode to the position and callsign beside them.
L
3.2.2
Quality indicators. Position integrity (NIC), position accuracy (NACp) and source integrity (SIL), carried with each track.
A position without integrity data is marked and cannot clear an alert.
M
3.2.3
ASTERIX framework. Category, length and field parsing driven by machine-readable definitions, in its own process.
Unknown items are skipped safely, and 10 million fuzzed packets cause no crash or hang.
L
3.2.4
Category 021 and 048 input. ADS-B reports (edition 2.7) and radar reports (edition 1.32) over UDP multicast, with a source table.
A recorded capture decodes the same as an independent decoder, field by field.
L
3.2.5
Category 062 output. System tracks (edition 1.21) for an external display.
The 21-byte message below decodes correctly, and re-encoding it gives the same bytes.
M
3.2.6
Your own receiver (optional). A USB radio and antenna feed the decoder. Data from your own receiver costs no OpenSky credits.
Frames from your own antenna appear on the globe.
S
ID
Requirement
Proven by
HT-SUR-01
The gateway shall reject a frame that fails its parity check.
Test
HT-SUR-02
The gateway shall keep running when it receives malformed or unknown input.
Test
HT-SUR-03
Every track shall name the sensors that contribute to it.
Test
Test data: one ASTERIX message and three ADS-B frames
ASTERIX message, 21 bytes: 3E 00 15 99 0C 00 01 54 60 00 00 9E 1C 33 00 22 81 D1 00 2A 00
Bytes
Item
Value
3E
Category
62
00 15
Length
21 bytes
99 0C
Which items
follow
00 01
Source
SAC 0, SIC 1
54 60 00
Time, UTC
12:00:00
00 9E 1C 33
Latitude
55.5856° N
00 22 81 D1
Longitude
12.1314° E
00 2A
Track
42
00
Status
0
Frames
Decode to
8D40621D58C382D690C8AC2863A7 8D40621D58C386435CC412692AD6
ADS-B: 52.2572° N, 3.9194° E, 38,000 ft
8D4840D6202CC371C32CE0576098
ADS-B: callsign KLM1023, address 4840D6
3.3 Recognised air picture
Sub-tasks: 5. Sessions: 14. Needs: 3.2.
One helicopter seen by ADS-B, by radar and by a partner must be one track with one number. Defence users call the result the recognised air picture: fused, identified and honest about quality. Over the Baltic that includes satellite navigation interference. A station on Bornholm logged 30 events by August 2026, against 16 in all of 2025.
Aviation ideas: Track fusion; identity; APP-6 and MIL-STD-2525 symbols; jamming and spoofing; Cursor on Target
Engineering ideas: Data association; interacting multiple models; grid aggregation; filtered gateways
ID
What you build
Done when
Size
3.3.1
Correlation. Match by ICAO address, then by position and velocity when there is no address, with stable system track numbers.
200 aircraft on two sensors give no swapped track and at most 1% duplicates.
L
3.3.2
Fusion filter. Cruise, turn and hover models run side by side, with noise and bias per sensor.
Fused error is no worse than the best single sensor in each flight phase.
L
3.3.3
Identity and symbols. Friend, neutral, unknown and suspect, set by rule or by hand with a reason, drawn with the milsymbol library.
Each change is recorded, and symbols stay legible at 100% and 200% zoom.
M
3.3.4
Interference monitor. Watch for integrity drops and position jumps per grid cell, and mark suspected jamming or spoofing.
Injected interference near Bornholm is flagged within 60 s. The clean scenario flags nothing.
M
3.3.5
Tactical exchange. Send and receive Cursor on Target messages through a filter that passes only releasable tracks.
A TAK-compatible client shows the permitted tracks and nothing else.
M
ID
Requirement
Proven by
HT-RAP-01
The system shall keep one track number for one aircraft while at least one sensor sees it.
Test
HT-RAP-02
The interface shall show the position quality of every fused track.
Test
HT-RAP-03
The system shall never send a track to an external system unless a release rule allows it.
Test
3.4 Terrain awareness and warning
Sub-tasks: 5. Sessions: 14. Needs: 2.6, 2.7.
The UK regulator names controlled flight into terrain as a major cause of helicopter accidents, mostly at night or in poor visibility. Airborne systems follow ETSO-C194, and ED-285 offshore. What you build is a ground-side advisory monitor, not a certified airborne warning.
Aviation ideas: Controlled flight into terrain; HTAWS modes; look-ahead time; nuisance alerts
Engineering ideas: Raster tiling; maximum-preserving reduction; predictive geometry; alert tuning
ID
What you build
Done when
Size
3.4.1
Elevation pipeline. Denmark's 0.4 m height model reduced to a 10 m grid that keeps the highest point, never the average.
A check over 1,000 random cells finds no source height above the grid value.
L
3.4.2
Look-ahead volume. Project the predicted path 30 to 60 s ahead, widen it with uncertainty, and find the highest ground inside.
1,000 tracks take at most 250 ms.
L
3.4.3
Caution and warning. Closure on terrain, sink rate and obstacles, with thresholds by flight phase.
A normal Roskilde approach is silent. A descent towards high ground gives a caution, then a warning.
M
3.4.4
Offshore mode. The sea gives no terrain contour, so use height, sink rate and loss of airspeed near a helideck.
Normal platform approaches are silent. The low-energy approach alerts at least 10 s before impact.
M
3.4.5
Nuisance tuning. Replay recorded and simulated traffic, count alerts per flight hour, adjust and run again.
The nuisance rate is published with every change of threshold.
M
ID
Requirement
Proven by
HT-TWS-01
The system shall issue a caution before a warning for the same threat, unless the time left is already below the warning threshold.
Test
HT-TWS-02
The terrain used shall never be lower than the source data within any grid cell.
Analysis
HT-TWS-03
The interface shall state that alerts are advisory and not for navigation.
Inspection
3.5 Offshore flight following and search support
Sub-tasks: 6. Sessions: 11. Needs: 2.6, 2.7.
EU rules require a monitored tracking system for offshore flights in a hostile environment, from departure to final destination. In the Danish North Sea the clock is strict, as the figure shows. This feature turns a tracker into an operations-room tool.
Figure: alerting phases, in minutes after the expected time.
Case
Waiting
Uncertainty, then alert
Distress
En route, after a missed report
0 to 3 min
3 to 10 min
from 10 min
Helideck arrival, after the ETA
0 to 5 min
5 to 10 min
from 10 min
Offshore alerting times from AIP Denmark, ENR 1.1, section 8.4. Check the current amendment when you build 3.5.3.
Aviation ideas: Operations-normal calls; INCERFA, ALERFA and DETRESFA; last known position; IAMSAR search patterns
Engineering ideas: Durable timers; workflow state; geodesic geometry; GPX export; report generation
ID
What you build
Done when
Size
3.5.1
Flight plan and people on board. Route, helidecks, endurance, ETA and number on board. The count only, no names.
A flight cannot go active without endurance and a number on board.
M
3.5.2
Progress monitoring. Reporting points, the operations-normal timer, ETA drift and point of no return.
With more than 20 minutes between points, a call is expected 15 minutes after the last report.
M
3.5.3
Alerting phases. Uncertainty, alert and distress, with the AIP Denmark timings held as configuration.
A fake clock proves the 3 and 10 minute en-route limits and the 5 and 10 minute helideck limits.
M
3.5.4
Last known position and search area. Last position, drift from wind and current, a growing circle, and helicopters in range.
The area matches a worked example at 10, 30 and 60 minutes.
M
3.5.5
Search patterns. Expanding square, parallel track and sector search, exported as GPX.
Leg lengths and turns match the textbook geometry for a given track spacing.
M
3.5.6
Log and handover. A time-stamped event log and a shift handover report as PDF.
The report can be rebuilt from the log alone.
S
ID
Requirement
Proven by
HT-OFF-01
The system shall monitor every active offshore flight from departure until its arrival message.
Test
HT-OFF-02
The system shall start each alerting phase at its configured time, including after a service restart.
Test
HT-OFF-03
The system shall store the number of people on board and no passenger names.
Inspection
3.6 Identity, access control and audit
Sub-tasks: 5. Sessions: 12. Needs: 2.5.
Need-to-know is a design rule in defence. Access depends on role and on the label of the data, and every look at sensitive data leaves a trace that not even an administrator can quietly change.
Aviation ideas: Need-to-know; release labels (STANAG 4774 and 4778); separation of duties
Engineering ideas: OpenID Connect with PKCE; attribute-based rules; row-level security; hash chains
ID
What you build
Done when
Size
3.6.1
Single sign-on. Keycloak, OpenID Connect with PKCE, short-lived tokens and a second factor.
A scan finds no API endpoint or WebSocket destination that answers without a token.
M
3.6.2
Role model. Observer, operator, supervisor, investigator, administrator and auditor, with duties kept apart.
A generated matrix tests every endpoint against every role.
M
3.6.3
Labels and release rules. Training labels on tracks, areas and replays, enforced on the server for REST, WebSocket and export.
An observer never receives a restricted track, not even as part of a count.
L
3.6.4
Append-only audit. Hash-chained records, an insert-only database role, and signed checkpoints kept outside the database.
Editing or deleting one row as database superuser is detected.
M
3.6.5
Emergency access. Time-limited elevation with a reason, an immediate notice and a review by a second person.
Access ends on time and appears in the auditor's queue.
M
ID
Requirement
Proven by
HT-SEC-01
The system shall deny access by default on every interface.
Test
HT-SEC-02
The system shall record who viewed, changed or exported restricted data, and when.
Test
HT-SEC-03
The system shall detect any change to a stored audit record.
Test
3.7 Air-gapped Kubernetes delivery
Sub-tasks: 5. Sessions: 16. Needs: 3.6.
Many defence sites have no internet. Images, charts, map tiles, terrain, 3D models and vulnerability data must all arrive in one verified package, and the receiving side must be able to prove that nothing changed on the way.
Aviation ideas: Closed networks; controlled media transfer; release authority
Engineering ideas: Helm; network policies; Gateway API; operators; offline tiles; Zarf packages; rollback
ID
What you build
Done when
Size
3.7.1
Charts and cluster policy. Helm charts with limits, probes, network policies and the restricted pod security profile.
A fresh k3s cluster deploys cleanly, and a policy scan reports no violation.
L
3.7.2
Stateful services. CloudNativePG for PostGIS, Strimzi for Kafka, and the Gateway API for entry, since Ingress NGINX is retired.
Draining one node loses no event.
L
3.7.3
Offline maps and models. Imagery, terrain, fonts and glTF files, packed and served locally.
With outbound traffic blocked, the browser makes no external request.
M
3.7.4
Signed transfer package. One archive with images, charts, tiles, bills of materials and signatures, plus a verify-and-install script.
It installs with the network unplugged, and a tampered layer is refused.
L
3.7.5
Upgrade and rollback. Versioned releases with database changes that work for both old and new code.
Version N to N+1 and back, on a copy of real data, with at most 5 minutes of outage.
M
ID
Requirement
Proven by
HT-DEP-01
The system shall install and run with no connection to any external network.
Test
HT-DEP-02
The installer shall refuse a package whose signature or hashes do not match.
Test
HT-DEP-03
The system shall return to the previous version without loss of recorded data.
Demonstration
3.8 Throughput, resilience and observability
Sub-tasks: 6. Sessions: 16. Needs: 3.3, 3.4, 3.7.
A claim such as “handles 5,000 tracks” means nothing without a load model, a time budget per step and a graph. This feature turns performance and failure from opinion into measurement.
Aviation ideas: Degraded modes; continuity of service; peak traffic assumptions
Engineering ideas: Virtual threads and bounded pools; Java Flight Recorder; OpenTelemetry; error budgets; fault injection
ID
What you build
Done when
Size
3.8.1
Load model. 5,000 tracks at one report per second and 200 clients, with steady, burst and recovery profiles.
One command runs the test and stores the result with the commit.
M
3.8.2
Concurrency tuning. Virtual threads for waiting, a bounded pool for geofence and terrain work, and @ConcurrencyLimit around the database.
p95 from receipt to screen stays at or below 1 s at full load, with a flight recording to explain why.
L
3.8.3
Telemetry. OpenTelemetry traces, metrics and logs from ingest to browser, with a trace ID on each alert.
One alert can be followed through every hop in a single trace.
M
3.8.4
Service levels and runbooks. Objectives, burn-rate alerts, dashboards and one runbook per alert.
In a drill, the runbook alone is enough to restore service.
M
3.8.5
Failure testing. Kill the broker, the primary database and a node, and define what still works in each case.
The picture degrades as designed and recovers within 60 s, with no silent data loss.
L
3.8.6
Backup and restore. Point-in-time recovery, rehearsed on a schedule.
A restore to a chosen minute loses at most 5 minutes of data and takes at most 60 minutes.
M
ID
Requirement
Proven by
HT-PER-01
The system shall process 5,000 reports per second and show 95% of them within 1 s.
Test
HT-PER-02
The system shall recover from the loss of any single component within 60 s.
Test
HT-PER-03
The system shall tell operators which functions are degraded, and why, within 10 s.
Test
3.9 Assurance case and verification suite
Sub-tasks: 5. Sessions: 14. Needs: 3.1, 3.5, 3.8.
DO-278A, published in Europe as ED-109A, sets six assurance levels for ground systems and asks for evidence, not effort. You follow its logic at training scale. The result is not a compliance claim, and the evidence pack says so.
Aviation ideas: Assurance levels AL1 to AL6; hazard analysis; independence; requirements-based testing
Engineering ideas: Traceability both ways; mutation testing; independent oracle; evidence as pipeline output
ID
What you build
Done when
Size
3.9.1
Hazards and assurance levels. Missed alert, false alert, frozen picture, wrong position: rate each, then set a level per component.
Every hazard points to a requirement that reduces it and a test that proves it.
M
3.9.2
Requirements-based tests. Normal and robustness cases for each requirement in this roadmap.
Requirements and tests trace to each other, with no orphan on either side.
L
3.9.3
Coverage and mutation testing. Statement and branch coverage, plus PIT mutation testing on the alerting code.
Alerting modules reach 100% statement, 90% branch and 80% mutation score, with each gap explained.
L
3.9.4
Independent check. Write the geofence and terrain checks a second time in Python, and compare on a million random cases.
There is no unexplained difference.
M
3.9.5
Evidence pack. Plans, matrix, results, bills of materials, open problems and a configuration index, built by the pipeline.
A reviewer answers ten set questions using the pack alone.
M
ID
Requirement
Proven by
HT-ASR-04
Every requirement shall trace to at least one verification, and every verification to a requirement.
Test
HT-ASR-05
Every identified hazard shall have a mitigation with verified evidence.
Inspection
HT-ASR-06
The evidence pack shall be generated by the pipeline, never assembled by hand.
Inspection
Service levels
Every target is a number that a script measures and stores with the release.
Quality
Target
Needed at
Defined in
Receipt to screen, 500 tracks
95% within 1 s
G2
HT-LIV-01
Receipt to screen, 5,000 reports per second
95% within 1 s
G3
HT-PER-01
Airspace alert after the first report inside
2 s or less
G2
HT-AIR-01
Warning that the picture is frozen
10 s or less
G2
HT-LIV-02
Traffic API, 500 tracks
95% within 100 ms
G1
1.5.1
Globe frame rate, 500 tracks
50 frames per second or more
G1
HT-GEO-03
Recovery after losing one component
60 s or less
G3
HT-PER-02
Restore from backup
5 minutes of data, 60 minutes of time
G3
3.8.6
Availability in a 7-day soak test
99.9%, or 10 minutes of outage
G3
3.8.4
Retention of positions
48 hours at least, 30 days by default
G2
HT-TRL-01
Where the one second goes
The latency target is split over the steps from receipt to screen, in milliseconds. The split is for finding the slow step. It does not predict the total, because 95th percentiles do not add up.
Figure: split of the budget.
Step
Milliseconds
Decode and publish
50
Track filter
100
Alert checks
200
Push to client
150
Browser
100
Reserve
400
Total
1,000 ms
How to measure
Stamp each report on receipt and compare with the moment the browser draws it. Keep both clocks in step on one time source.
Run the same load profile on the same machine, and store the result with the commit.
Report the 95th and 99th percentile and the worst case. Leave averages out.
Write down your reference laptop once: model, memory, graphics, browser and screen size. Every frame-rate target refers to it.
Verification and assurance
Every claim in a release has to be followed back to a test, and every test back to a reason.
Figure: chain of evidence, linked in both directions.
Hazard (what could go wrong) ↔ Requirement (HT-AIR-01) ↔ Decision (design record) ↔ Code (commit) ↔ Test (carries the ID) ↔ Evidence (built by the pipeline)
Read left to right it answers “is this risk covered?”. Read right to left it answers “why does this test exist?”.
Test levels
Level
What it proves
Tools
Runs
Unit and property tests
Units, time rules, geometry, state machines
JUnit 6, a property-testing library, Vitest
Every change
Integration
Real PostGIS and Kafka behaviour, migrations
Testcontainers
Every change
Contract
API, events and both traffic sources keep their promises
OpenAPI and Protobuf checks
Every change
End to end
Scenarios S1 to S7 from source to screen
Simulator and Playwright
Every change (S1), nightly (all)
Performance
Latency budget, frame rate, throughput
Simulator load profiles, Java Flight Recorder
Nightly from Phase 2
Failure and recovery
Degraded modes, failover, restore
Fault injection on k3s
Before each release
Security
Access matrix, scans, parser fuzzing
Generated role tests, image scan, fuzzer
Every change and weekly
Independent check
Alert geometry written a second time
Python and Shapely
Nightly from 3.9
How much proof is enough
DO-278A defines six assurance levels for ground systems. AL1 is the strictest and corresponds to level A in DO-178C for airborne software. AL3 corresponds to level C and AL5 to level D. AL4 has no airborne counterpart. HeliTrack uses two of them as a yardstick:
Part of the system
Training level
Evidence before release
Alerting, tracking and altimetry
Modelled on AL3
Requirements-based normal and robustness tests, 100% statement and 90% branch coverage, 80% mutation score, independent check of alert geometry
Everything else
Modelled on AL5
Requirements-based tests, 80% line coverage, reviewed open problems
This is a learning target. A compliance claim would also need an approved safety assessment, independent quality assurance, tool qualification and an authority that accepts the evidence.
Four hazards to design against
Hazard
How it could happen
First line of defence
Missed alert
Wrong height reference, lost event, expired airspace data
2.1, 2.4, 2.5
False or repeated alert
Boundary flight, noisy position, badly set thresholds
2.5, 2.7, 3.4
Frozen picture that looks live
Broken connection, stalled consumer, crashed browser tab
2.3, 3.8
Wrong position shown as right
Spoofed or degraded satellite position, swapped tracks
3.2, 3.3
Ten questions for a reviewer
Feature 3.9 is finished when someone who did not build the system can answer all ten from the evidence pack.
Which version is this, and what exactly is inside it?
Which requirements were in scope, and which were left out?
Which test proves a given requirement, and did it pass on this version?
Which hazard does that requirement reduce?
What changed since the last release, and why?
Which problems are still open, and why are they acceptable?
Which code is not covered by tests, and why is that safe enough?
Who checked the alert geometry independently, and what differed?
Which third-party parts are included, and which known vulnerabilities do they carry?
How do I rebuild, install and roll back this version?
What the evidence pack holds
Part
Content
Answers
Configuration index
Tag, image hashes, data set versions, build instructions
1, 10
Requirements and hazard list
Scope, assurance level, links between the two
2, 4
Traceability matrix
Requirement to test to result, both ways
3, 4
Test, load and failure results
Raw output with the commit that produced it
3
Change log and decisions
Differences from the last release, with reasons
5
Open problem report
Each known problem, its effect and why it is accepted
6
Coverage and mutation report
Gaps listed one by one with a reason
7
Independent check report
Method, cases, differences found
8
Bill of materials and scans
Every part, its licence and its known vulnerabilities
9
Security and regulation
Access rules arrive in Phase 3, but the threats shape the design from the first adapter.
Threats and controls
Threat
Control
Built in
False or spoofed ADS-B
Quality fields, plausibility checks, comparison with radar
3.2, 3.3
Malformed packets at the gateway
Separate process, strict parser, fuzzing in the pipeline
3.2
Stolen session or token
Short-lived tokens, PKCE, second factor, deny by default
3.6
Insider edits the record
Hash-chained audit with checkpoints kept elsewhere
3.6
Tampered update media
Signed package, verified before anything is unpacked
1.7, 3.7
Vulnerable library at a closed site
Bill of materials and offline vulnerability data in each package
1.7, 3.7
Rules that shape the design
Rule
What it says
What it means here
Features
DO-278A / ED-109A
Software assurance for ground systems in air navigation and air traffic management. Six levels, AL1 the strictest.
The model for requirements, traceability and evidence
1.7, 3.9
SPA.HOFO, Regulation (EU) 965/2012
Offshore helicopter operators need monitored tracking. Guidance asks for 48 hours of retained data.
Source of the retention and flight-following requirements
2.2, 3.5
Part-IS, Regulation (EU) 2023/203
Information security management in aviation, air navigation providers included. Applies since 22 February 2026.
Shapes audit, monitoring and incident records
3.6, 3.8
NIS2, Danish Act 434 of 6 May 2025
Cybersecurity duties for essential and important entities, transport included. In force since 1 July 2025.
Shapes access control, recovery and reporting
3.6, 3.8
Cyber Resilience Act, Regulation (EU) 2024/2847
Reporting duties since 11 September 2026, main duties from 11 December 2027. Products made only for defence are excluded.
Bill of materials, and a way to report vulnerabilities
1.7, 3.7
GDPR
An aircraft address can point to a private owner.
Short retention, and no passenger names
1.3, 3.5
Standing security rules
Until 3.6 is done, the platform runs on your own machine and listens on localhost only.
No release carries a known critical vulnerability. High ones are fixed or explained within 30 days.
Classified or operational military data, and the names of real people, never enter the project, not even for a test.
Orientation for a training project, not legal advice.
Environments and delivery
The same images run everywhere. Only configuration and data differ.
Environment
Runs on
Purpose
Traffic
Local
Docker Compose
Daily work and demos
Live or simulated
Pipeline
Throw-away containers
Proof for each change
Recorded and simulated
Staging
k3s, one node
Release candidates, load tests
Simulated at scale
Closed site
k3s, three nodes, no internet
Offline installation, failure tests
Simulated, then your own receiver
Delivery to a closed site
Figure: the way to a closed site. Nothing flows back except the written record.
Step
Where
Action
Details
1
Connected side
Pipeline
test, scan, build
2
Connected side
Sign
images, charts, tiles
3
Connected side
Package
one archive, hash list
4
Connected side
Release
approval on record
5
Between the two
Media
carried across
6
Closed site
Verify
before unpacking
7
Closed site
Install
local registry, Helm
8
Closed site
Prove
smoke test, scenario S1
9
Closed site
Record
version, hashes, result
Release rules
Work on short branches and merge to one main line that can always be released.
Tag a release at each gate: v0.1 at G1, v0.5 at G2 and v1.0 at G3. Tag smaller releases whenever a feature is complete.
Every database change works with the version before it, so a rollback never needs a restore.
One release holds images, charts, tiles, models, bills of materials, signatures and its evidence pack. If one is missing, it is not a release.
Rebuild and rescan the current release every month, even when nothing has changed. New vulnerabilities appear in old code.
What still works when something fails
Lost part
Operator still has
Operator loses
Shown as
Live feed
Coasting tracks, then the last picture with its age
New positions
Feed STALE
Kafka
Last picture with its age
New positions and alerts
DATA FROZEN
PostGIS
Live picture, airspace alerts from memory
Trails, search, replay
HISTORY OFFLINE
Weather
Everything else
Corrected altitude
UNCORRECTED beside each altitude
Risks
Ten things that could stop or spoil the project, with the first sign to look for.
Risk
Early sign
Response
Where
Scope outgrows your evenings
Two features in a row take over 150% of plan
Re-size at the next gate, or switch to the short path
All
Altitude reference errors
A parked helicopter floats or sinks
One conversion service and golden test values
1.6, 2.4
Alert fatigue
You start to ignore your own alerts
Publish the nuisance rate from the first alert on
2.5, 2.7, 3.4
OpenSky limits or terms change
429 replies rise, or a notice from OpenSky
The simulator is a full source; own receiver as backup
1.3, 1.4
Airspace data published by mistake
Real geometry in a public commit
Private data repository and a pipeline check
2.5
Sensitive flights shown in public
A live feed in a demo or video
Public demos use the simulator only
1.4
Library lock-step
React 19.4 arrives before React Three Fiber accepts it
Pin versions; upgrade in one planned step per gate
1.5, 2.8
Offline map size
The transfer package passes your media size
Clip to the Danish area and cap zoom levels early
1.6, 3.7
Standards behind a paywall
You need the text of DO-278A or ED-285
ASTERIX is free; use public guidance for the rest
3.4, 3.9
Mistaken for an operational system
Someone asks to use it for real flights
“Not for navigation” on every screen and export
3.4, 3.5
Review this table at each gate. Remove what no longer applies, and add what surprised you. A risk without an early sign is only a worry, so each new entry needs one.
Turning the work into a new job
The platform is also a set of answers for employers in Danish aerospace and defence.
Company
What it does
Your closest features
Terma
Builds C-Flex, a naval command and control system with track management, ADS-B and transponder inputs, and search-and-rescue tools.
3.2, 3.3, 3.5
Systematic
Builds the SitaWare command and control suite. A Danish contract for a counter-drone command system was announced on 8 October 2026.
2.3, 3.3, 3.6, 3.7
Naviair
Runs Danish air traffic services, publishes AIP Denmark, and belongs to COOPANS, the group that maintains and develops the TopSky air traffic system.
2.5, 3.2, 3.8, 3.9
Based on public product pages and announcements. None of the companies is connected to this project.
What to show, gate by gate
Gate
Show
Say
G1
A five-minute video with simulated traffic, the decision records and the published matrix
“Here is a requirement, here is its test, and here is the commit that broke it.”
G2
The Kastrup entry and the Horns Rev hoist, plus your altimetry test table
“The same helicopter has four altitudes. This is how I keep them apart.”
G3
An installation with the network unplugged, a replay, and one page of the evidence pack
“You can check every claim here without asking me.”
Keep the public repository clean
Simulated traffic and invented airspace only, with a line in the read-me that says so.
A licence for your code, and credit for DMI, OpenSky and every model you use.
Your own words in each decision record. Be ready to explain the option you rejected.
State plainly where an AI mentor helped, and be able to explain every line without it.
Learn the vocabulary
Plot, track, coasting, datum, closest point of approach, nuisance rate, degraded mode. By gate G2 you will have built something for each of these words. Use them when you describe your work.
Living roadmap
Finishing a phase changes what is worth building next. These ideas wait outside the plan until a gate lets them in.
After Phase 1
Candidate
Why it is worth considering
Second live source
Your own receiver or another feed behind the same port. Proves the adapter design early.
Traffic statistics
Where and when helicopters fly in Denmark, from your own stored data.
Tablet view
A field layout for one-handed use, driven by the same API.
After Phase 2
Candidate
Why it is worth considering
Ships on the picture
AIS vessel traffic beside helicopters, for rescue vessels and decks that move.
Drone awareness
Remote identification and unmanned traffic. In October 2026 Systematic won a Danish contract for a counter-drone command system.
Weather hazards
Icing and lightning along the route, from the same DMI service.
After Phase 3
Candidate
Why it is worth considering
Anomaly detection
Learned patterns of normal traffic, with an explanation for every flag.
Standard data exchange
AIXM for airspace and FIXM for flights, the formats behind European information sharing.
One-way gateway
Two security domains joined by a link that can only send in one direction.
Vibration health data
A stream of rotor and gearbox indicators beside the flight track.
How to re-plan at a gate
Compare planned and used sessions, and correct the remaining sizes.
List what you learned that the plan did not expect.
Pick at most two candidates. Give each an ID, sub-tasks, checks and requirements before you accept it.
Remove or postpone something of the same size, unless you have the time to spare.
Issue a new revision of this document with the date and the reasons.
Glossary
ADS-B: Aircraft broadcast their own satellite position and identity on 1090 MHz.
AIP: The official aeronautical publication of a state. Naviair publishes the Danish one.
AIRAC: The 28-day cycle on which aeronautical data changes worldwide.
ASTERIX: EUROCONTROL's binary format for exchanging surveillance data, split into categories.
AL1 to AL6: Assurance levels in DO-278A. AL1 is the strictest.
APP-6: NATO's standard for military map symbols. MIL-STD-2525 is the US counterpart.
Coasting: Continuing a track by prediction while no reports arrive.
CPA: Closest point of approach: where and when two paths come nearest.
CPR: Compact position reporting: how ADS-B packs a position into few bits.
CTR, TMA: Control zone at an airport, and the terminal area above and around it.
Cursor on Target: A small message format for sharing positions between tactical systems.
CZML: Cesium's format for objects that change over time.
DVR90: The Danish height reference, close to mean sea level.
EGM2008: A global model of mean sea level, used where the Danish grid ends.
Ellipsoid: The smooth mathematical Earth of WGS-84. Satellite heights refer to it.
FIZ, HTZ: Flight information zone, and the helicopter traffic zone around an offshore helideck.
Geoid: The surface that mean sea level would follow. In Denmark it lies 34 to 41 m above the ellipsoid.
HOFO: Helicopter offshore operations, a specific approval under EU air operations rules.
HTAWS: Helicopter terrain awareness and warning system.
ICAO address: The 24-bit identity of an airframe. Danish addresses run from 458000 to 45FFFF.
INCERFA, ALERFA, DETRESFA: The uncertainty, alert and distress phases that start a rescue response.
KRaft: Kafka's built-in cluster control. It replaced ZooKeeper.
NIC, NACp, SIL: ADS-B fields for position integrity, position accuracy and source integrity.
NOTAM: A short notice of a temporary change, such as an activated area.
Nr: Main rotor speed, usually shown as a percentage of nominal.
Nuisance rate: Alerts per flight hour that needed no action.
Plot, track: A plot is one detection by one sensor. A track links plots of the same aircraft over time.
Pressure altitude: Altitude against 1013.25 hPa. This is what a transponder sends.
QNH: The local pressure setting that makes an altimeter show height above sea level.
Rate-one turn: A turn of 3° per second, a full circle in two minutes.
SAC/SIC: Two bytes that identify the sensor behind an ASTERIX message.
Squawk: The four-digit transponder code, digits 0 to 7 only.
STANAG: A NATO standardisation agreement.
STOMP: A simple messaging protocol that runs over WebSocket.
WGS-84: The global coordinate system used by satellite navigation.
Sources
Checked on 29 December 2026. For legal or safety matters, read the original.
Technology
Spring Boot 4.2.1 managed versions: github.com/spring-projects
Support dates: Java, Spring Boot, Kafka, PostgreSQL, RabbitMQ: endoflife.date
Kafka versions in Strimzi 1.4.0: github.com/strimzi
PostGIS container images: github.com/postgis
Kafka container image: hub.docker.com
JTS version used by Hibernate Spatial: github.com/GeoLatte
ST_Simplify source, PostGIS 3.7.1: github.com/postgis
Front-end package versions: npmjs.com
Spring resilience annotations: github.com/spring-projects
Ingress NGINX retirement: github.com/kubernetes
Data
OpenSky REST API and terms: openskynetwork.github.io
DMI access without a key: dmi.dk
DMI licence: dmi.dk
Turbine register: ens.dk
Turbine register field description: ens.dk
Danish height model: scalgo.com
DVR90 geoid grid, 2023: github.com/OSGeo
Aerodrome positions: ourairports.com
Coastlines on the cover: naturalearthdata.com
National ICAO address blocks: github.com/wiedehopf
Aviation and defence
AIP Denmark ENR 1.1, offshore helicopters: aim.naviair.dk
AIP Denmark AD 3.1, helidecks: aim.naviair.dk
AIP Denmark GEN 0.1, copyright: aim.naviair.dk
AIP amendment 05/26, Thor wind farm: aim.naviair.dk
SPA.HOFO.150, UK copy of the EU text: regulatorylibrary.caa.co.uk
Guidance on 48-hour retention: regulatorylibrary.caa.co.uk
ADS-B decoder used for the test frames: github.com/junzis/pyModeS
ASTERIX definitions and test decoder: github.com/zoranbosnjak
Horns Rev hoist tender: mercell.com
CAP 1519, offshore terrain warnings: caa.co.uk
ETSO-2C522 and ED-285: easa.europa.eu
ASTERIX Category 062: eurocontrol.int
ASTERIX categories and editions: eurocontrol.int
DO-278A and DO-178C levels: ldra.com
Satellite navigation interference: easa.europa.eu
Bornholm interference counts: pravda.com.ua, 10 August 2026
Regulation and employers
Part-IS applicability: easa.europa.eu
NIS2 in Denmark: lexmundi.com
Cyber Resilience Act dates: commission.europa.eu
Cyber Resilience Act exclusions: kirkland.com
Terma C-Flex: terma.com
Terma C-Flex search tools: terma.com
Systematic counter-drone contract: janes.com
COOPANS and TopSky: ted.europa.eu
Calculated for this document
Distances, radio horizon, altimetry offsets, turn radius, bank angle, prediction errors and geoid heights were computed from standard formulas and the DVR90 grid. The ADS-B test frames were decoded with pyModeS and the ASTERIX message with libasterix. Sizes and sessions are planning assumptions.