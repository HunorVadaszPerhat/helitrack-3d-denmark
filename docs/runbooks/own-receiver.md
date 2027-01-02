# Own 1090 MHz Receiver Runbook

Shows aircraft that your own antenna hears on the 3D globe (Sub-Task 3.2.6, optional). The data is yours and costs no OpenSky credits.

> **Training project — not for navigation.** Public demos use the simulator only: do not publish recordings of real medical, police or military flights.

```text
antenna + USB radio -> readsb / dump1090 -> surveillance gateway -> Kafka -> backend -> 3D globe
                       TCP 30002, AVR text   own process          surveillance.raw  /api/v1/tracks
```

The gateway decodes the radio frames in its own process. The backend only sees validated events.

## 1. What you need

- An RTL-SDR USB radio and a 1090 MHz antenna with a clear view of the sky.
- `readsb` or `dump1090-fa`, on this machine or on another one such as a Raspberry Pi.
- The local stack from the [start-up runbook](local-startup.md), Java 25, and the packaged backend:

```bash
docker compose up --wait
(cd backend && ./mvnw -DskipTests package)
```

## 2. Start the radio

```bash
# readsb: the raw output port is off by default
readsb --device-type rtlsdr --net --net-ro-port 30002 --net-bind-address 127.0.0.1

# or dump1090-fa: raw output is on port 30002 by default
dump1090-fa --net --net-bind-address 127.0.0.1
```

If the radio runs on another machine, leave out `--net-bind-address 127.0.0.1` and open the port to your home network only. The raw port has no password.

Check that frames arrive. Lines such as `*8D4840D6202CC371C32CE0576098;` should scroll past:

```bash
nc 127.0.0.1 30002
```

## 3. Start HeliTrack

Run each block in its own terminal, from the repository root.

```bash
# Backend: show receiver tracks, and switch the simulator off to see only real traffic
cd backend
HELITRACK_RECEIVER_ENABLED=true HELITRACK_SIM_FEEDER_ENABLED=false \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

```bash
# Surveillance gateway: same JAR, separate process
HELITRACK_RECEIVER_HOST=127.0.0.1 \
  java -Dloader.main=dk.helitrack.gateway.SurveillanceGatewayMain \
  -cp backend/target/helitrack-backend-0.1.0-SNAPSHOT.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher --receiver
```

```bash
cd frontend && npm run dev
```

All settings are listed in [`.env.example`](../../.env.example).

## 4. Verify ("Done when")

Open <http://127.0.0.1:5173/globe>. Aircraft from your antenna appear marked `LIVE` with source `own-receiver`. The same list without the browser:

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, see sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" 'http://127.0.0.1:8080/api/v1/tracks?source=own-receiver'
```

If OpenSky or another source sees the same aircraft, the globe shows one symbol at the combined position and names all sources. `POS ±47 m` in its label means: in 95% of cases the aircraft is within 47 m of the symbol. `(assumed)` means that no source stated its accuracy, so this rests on a typical value.

A first position needs two frames, one even and one odd, within 10 s. An aircraft that leaves radio range turns `STALE` after 60 s and disappears after 5 minutes.

## 5. Try it without an antenna

A generated one-minute helicopter flight near Roskilde can stand in for the radio. Start this instead of step 2, and add `HELITRACK_RECEIVER_SIMULATED=true` to the gateway command so that the track is marked `SIMULATED`, never `LIVE`:

```bash
while read -r line; do echo "$line"; sleep 0.4; done \
  < backend/src/test/resources/adsb/simulated-roskilde-flight.avr | nc -l 127.0.0.1 30002
```

`SIMRCV01` appears just north-east of Roskilde airport. Press `1` for the Roskilde view and zoom out: that camera stands above the airport and looks north, so nearby aircraft start outside the picture.

This checks the software, not the sub-task: that needs frames from your own antenna.

## 6. Troubleshooting

The gateway logs its totals once a minute.

| Symptom | Likely cause | Fix |
| --- | --- | --- |
| `Link to receiver ... failed` | Radio software not running, or wrong host or port | Repeat the `nc` check in step 2. The gateway reconnects by itself. |
| `framesReceived` stays near 1 a minute | Only the heartbeat arrives | Check the antenna, its cable and its view of the sky. |
| `framesReceived` grows, `reportsEmitted` stays 0 | Only short replies, or aircraft on the ground | Wait for an airborne ADS-B aircraft. Surface positions are not decoded. |
| `malformed` grows with every line | Port 30005 (Beast) or 30003 (SBS) instead of 30002 | Use the raw AVR port. |
| `publishFailed` grows | Kafka is not reachable | Run `docker compose up --wait`. Reports are dropped meanwhile, because a late position must not look fresh. |
| `published` grows, globe stays empty | Backend flag off, or different source ids | Set `HELITRACK_RECEIVER_ENABLED=true`, and the same `HELITRACK_RECEIVER_SOURCE_ID` for both. |

HeliTrack does not need the position of your antenna. Do not commit it: it is your home address.
