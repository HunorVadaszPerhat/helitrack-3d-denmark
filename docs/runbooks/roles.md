# Roles Runbook

Give users a role, and change what a role may do (Sub-Task 3.6.2). Why it works this way: [ADR-0027](../adr/0027-role-model.md).

## The six roles

| Role | Sees | Does |
|---|---|---|
| `observer` | The present picture: aircraft, flights, alarms, search areas. **Nothing that is restricted** | Nothing |
| `operator` | The picture and the records: log, handovers, who changed what | Works on alarms, flights, searches and identities. Writes the log |
| `supervisor` | The same as an operator | The same, and approves exceptions: a hoist at a turbine, an airspace switched on or off |
| `investigator` | The same as an operator | Nothing |
| `administrator` | The state of the system. **No aircraft, no records** | Imports turbine data |
| `auditor` | The records, and [who has seen them](audit.md). **No picture** | Reviews emergency access |

[Every endpoint with every role](../verification/access-matrix.md). Which aircraft and areas are restricted: [Labels Runbook](labels.md)

In an emergency, an observer can work as operator and an operator as supervisor, for up to 60 minutes: [Emergency Access Runbook](emergency-access.md).

**Everybody has one role.** Somebody with two functions, for example an operator who also runs the system, gets two users. With two roles in one user, nothing works at all.

The role `administrator` is not the user `admin` of the Keycloak console. Only `admin` can create users and give roles.

To work with two users at the same time, open a private window for the second one. A token from `infra/scripts/get-token.sh` has the role of the user who confirms it in the browser.

## After pulling this version
The sign-in service reads its settings only when its database is empty. It has to start again with the new roles. **This deletes all users.** Aircraft, flights and logs stay.

```bash
docker compose stop keycloak
docker compose exec -T postgres psql -U postgres -c 'DROP DATABASE keycloak'
docker compose up --wait
./infra/scripts/create-user.sh op-7 operator
```

Start the backend again as well. In your authenticator app, delete the old entry.

## Give, change and take away a role
```bash
./infra/scripts/create-user.sh op-8 observer          # New user
./infra/scripts/create-user.sh op-8 --role operator   # Another role, in place of the old one
```

A change ends the sign-in of this user. An access token that is out already keeps the old role until it ends, up to 6 minutes. To lock somebody out, see [Sign-in Runbook](sign-in.md#administration).

If you change roles in the Keycloak console instead: **remove the old role first**, then end the sessions of the user.

## Change who may do what
1. A new endpoint answers nobody until it is in `AccessRules.java`. Choose the permission there, and what is [recorded](audit.md). Which role has which permission is in `Role.java`.
2. Measure the matrix again, and publish it:
   ```bash
   cd backend && ./mvnw -B test -Dtest=AccessMatrixTest -Dhelitrack.publish-access-matrix=true
   ```
3. Look at every changed line with `git diff docs/verification/access-matrix.md`. Is that what you wanted?
4. Run it again without the last option. `duties` may fail: then the change gives one role two duties that should be apart.
5. If the observer gets a new endpoint, `RestrictedTrackTest` fails until you say what it must not tell ([Labels Runbook](labels.md#check-it)).

## If something does not work
| What you see | Reason |
|---|---|
| "op-7 has no role here, or more than one" | Give one: `create-user.sh op-7 --role operator` |
| `HT_NOT_ALLOWED` with status 403 | The role does not allow this. The same answer comes for an address that does not exist |
| A button or a page is missing | The role cannot use it |
| "The sign-in service does not know the role" | See "After pulling this version" |
