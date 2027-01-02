# Audit Runbook

See who has viewed, changed or exported restricted data, and check that nobody has changed the records (Sub-Task 3.6.4). Why it works this way: [ADR-0029](../adr/0029-append-only-audit.md).

## After pulling this version
The database needs a new role, and the backend a new key. Without them it does not start. **Nothing is deleted.**

```bash
./infra/scripts/init-local-secrets.sh
docker compose up --wait
docker compose exec -T postgres bash /docker-entrypoint-initdb.d/20-bootstrap-helitrack.sh
```

Then build and start the backend again. On a new clone, the normal [start](local-startup.md) is enough.

## Look at it
```bash
./infra/scripts/create-user.sh aud-1 auditor
```

Sign in as this user, and open **Audit**. No other role has this page.

| Action | Meaning |
|---|---|
| `VIEW` | Looked at it. The same address again within 5 minutes is not recorded again |
| `EXPORT` | Got a file |
| `CHANGE` | Wanted to change something. The details are what was sent |
| `RESULT` | What came out of it. A status from 200 to 299 means that it was done. Without a result, nobody knows: look at the data |

**Emergency access** is at the top of the page: [how to review it](emergency-access.md#review-it).

## Check it
"Is it intact?" looks at every record. The server does the same at the start and every hour, and writes an error to its log: `The audit trail has been changed`.

**At each audit, write down the number and the hash that the page shows,** and compare the last ones: search for that record on the page, and hold the mouse over its hash. This is the only protection against somebody who controls the whole server.

Better still, keep a copy of `data/audit/checkpoints.txt` where no administrator can reach it. An old copy must be the beginning of the file. No output means that it is:

```bash
cmp -n "$(wc -c < old-copy.txt)" old-copy.txt data/audit/checkpoints.txt
```

## Try it
With a training system only. Edit one record as database superuser. Triggers and rights do not stop that:

```bash
docker compose exec -T postgres psql -U postgres -d helitrack \
  -c "SET session_replication_role = replica" \
  -c "UPDATE helitrack.audit_record SET user_name = 'somebody' WHERE sequence = 1"
```

"Check again" says `Record 1 has been changed`. Put the old name back, and it is intact again.

## If it says that something is wrong
**Do not repair anything.** Each of these can be an attack or an accident. First keep what there is:

```bash
docker compose exec -T postgres pg_dump -U postgres -d helitrack -t helitrack.audit_record > audit_record.sql
cp data/audit/checkpoints.txt checkpoints-copy.txt
```

| What it says | What can be the reason |
|---|---|
| Record 5 has been changed | Somebody has edited it |
| Record 5 does not follow record 4 | One of them was edited, with a new hash |
| Records 5 to 9 are missing | Somebody has deleted them. Or the backend was stopped while the database did not answer: then its log says `Records wait in memory` before that |
| Record 9 is not the one that the checkpoint … is for | Somebody has calculated all hashes again. Or the database was restored from a backup, or belongs to another directory |
| There are records … that were not written here | Somebody has added them. Or two backends use one database |
| Line 3 of the checkpoints is not signed by this system | Somebody has edited the file, the power failed while it was written, or the key is new |
| There is no checkpoint, The first checkpoint is for record 40 | The file was deleted, or the backend was started with another directory |

The message stays for good, as the record stays wrong. To start a new trail after the investigation, stop the backend, keep both copies, and empty both places together:

```bash
mv data/audit "data/audit-until-$(date +%F)"
docker compose exec -T postgres psql -U postgres -d helitrack \
  -c "SET session_replication_role = replica" \
  -c "TRUNCATE helitrack.audit_record"
```

## Settings
| Setting | Meaning |
|---|---|
| `HELITRACK_AUDIT_DIRECTORY` | Where the checkpoints are. Normally `data/audit`. Best on another disk than the database, in the backup, but not in the same one. In a container, mount a volume at `/data/audit` |
| `infra/secrets/audit_signing_key.secret` | The key. With a new one, all old checkpoints are no longer valid. Keep a copy |
| `infra/secrets/postgres_audit_password.secret` | The password of the role that can only add records |

## If something does not work
| What you see | Reason |
|---|---|
| The backend does not start: `The database role helitrack_audit is missing` | See "After pulling this version" |
| `The key for the audit trail is missing or too short` | The same |
| `Another backend writes … There can only be one` | Stop the other one |
| `HT_AUDIT_UNAVAILABLE` with status 503 | The database did not answer when the backend started, or more than 10,000 records wait. Look at the log of the backend, and start PostgreSQL |
| "3 more records wait for the database" | The database does not answer, or the password is wrong. They are stored within 10 seconds after it works again. **Do not stop the backend before that** |
