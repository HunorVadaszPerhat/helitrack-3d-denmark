# Labels Runbook

Decide which aircraft and areas are restricted, and check that an observer does not see them (Sub-Task 3.6.3). Why it works this way: [ADR-0028](../adr/0028-release-labels.md).

> **The labels are invented for training.** They are not a real classification. Never put classified data into this project.

| Label | Who sees it |
|---|---|
| `OPEN` | Everybody whose [role](roles.md) sees the picture |
| `RESTRICTED` | Operator, supervisor, investigator, and the auditor in the records. Not the observer, not the administrator |

## Aircraft
The list of ICAO addresses is a setting. Without it, the simulated rescue helicopter SIMSAR1 (`458806`) is restricted, so that there is something to see.

```bash
cd backend
HELITRACK_RESTRICTED_ADDRESSES=458806,458801 \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

- An empty value restricts nobody.
- A wrong address stops the backend. Otherwise somebody would believe that an aircraft is protected.
- **Which real aircraft need protection is sensitive itself. Never commit such a list.**
- A change needs a restart. It also counts for positions from before. An address that you take off the list opens its past.

## Airspace
Each dataset says who may see it: once at the top, and for single volumes that are different.

```json
{
  "airacCycle": "2026-13",
  "label": "OPEN",
  "volumes": [
    { "designator": "EKM-301-SYN", "label": "RESTRICTED", "…": "…" }
  ]
}
```

**If you have a dataset of your own, add the line at the top.** A volume without a label is refused: `EKX-1.label is missing`. What was in the database before this version is `OPEN`.

The label has nothing to do with the type of an airspace. A `RESTRICTED` area from the AIP is published, so its label is `OPEN`.

## See the difference
Sign in as an operator, and in a private window as an observer:

```bash
./infra/scripts/create-user.sh op-7 operator
./infra/scripts/create-user.sh guest-1 observer
```

On **Traffic**, the operator sees `SIMSAR1 [LABEL RESTRICTED]`. The observer does not, and the number of tracks is smaller. Above the page of the observer stands that there may be more than the page shows. It always stands there.

In the terminal, with the token of each of them ([Sign-in Runbook](sign-in.md)):

```bash
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/tracks |
  jq -c '.totalCount, (.tracks[] | [.systemTrackNumber, .callsign, .label])'
```

The numbers of restricted aircraft start at 32,768. So there is no gap in the numbers that the observer sees.

## Keep in mind
- **What an operator types is open.** A flight plan, and a position in the search area, can be seen by observers. Do not file a flight for a restricted helicopter if its route is a secret.
- **Two people can see two search areas.** Before you talk about one, look at its label.
- The log and the handover report are restricted as a whole. The label is on every page of the PDF.

## Check it
```bash
cd backend && ./mvnw -B test -Dtest='RestrictedTrackTest,AccessMatrixTest,RoleTest'
```

`RestrictedTrackTest` fails with "There is a new answer for observers" if you have added an endpoint. Put it into `questions` with its restricted data, and say whether an operator sees a difference.
