# Sign-in Runbook

Create users, sign in, and use the API from the terminal (Sub-Task 3.6.1). Why it works this way: [ADR-0026](../adr/0026-single-sign-on.md).

> Everything is still for this computer only. What somebody may do after signing in: [Roles Runbook](roles.md).

## After pulling this version
```bash
./infra/scripts/init-local-secrets.sh   # Adds the two new files, keeps the old ones
docker compose up --wait
(cd frontend && npm ci)
```

Your data stays. The sign-in service gets its own database in the PostgreSQL that is there.

## Create a user
```bash
./infra/scripts/create-user.sh op-7 operator
```

The last word is the role, see [The six roles](roles.md#the-six-roles). The script prints a password that works once. The name appears in the log with everything this user does. **Use a number or a function, not the name of a real person.**

## Sign in for the first time
1. Open <http://127.0.0.1:5173>. The browser goes to the sign-in page.
2. Enter the name and the password.
3. Scan the picture with an authenticator app, for example FreeOTP, and enter the code. No phone at hand? **Unable to scan?** shows the key as text, for a password manager that makes codes.
4. Choose your own password, with at least 12 characters.

Later you need your password and a code. After 30 minutes with no page open, or after 12 hours in any case, you have to sign in again. **Sign in again before a long shift,** so that it does not happen in the middle of an alarm.

## If something does not work
| What you see | What to do |
|---|---|
| "You are signed out" above the page | The page shows nothing new and no alarms. Copy what you have typed, then **Sign in** |
| "The sign-in service does not answer" | `docker compose ps keycloak`. If it is not running: `docker compose up --wait`. The page recovers by itself |
| "Sign-in did not work" | The same. Then **Try again** |
| "Invalid authenticator code" | A code works once and for about 30 seconds. Wait for the next one. Is the clock of the phone right? |
| "Invalid username or password", although it is right | After several wrong passwords, the account is locked for some minutes |
| Password or phone lost | `./infra/scripts/create-user.sh op-7 --reset` gives a new start, and ends all sessions of this user |
| `HT_SIGN_IN_UNAVAILABLE` from the API | The backend cannot read the keys of the sign-in service |

## From the terminal
Every request needs a token. This script asks you to sign in with the browser, and prints one:

```bash
TOKEN=$(infra/scripts/get-token.sh)
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/tracks
```

It works for 5 minutes. Do not paste it into a file, a message or a web page that decodes tokens. Before you confirm in the browser, compare the code there with the one in the terminal: otherwise you could let in somebody else.

## Administration
The console is at <http://127.0.0.1:8081/admin/>. User `admin`, password in `infra/secrets/keycloak_admin_password.secret`.

- **Lock somebody out at once:** realm `helitrack` → Users → the user → switch off **Enabled**, then **Sessions** → **Logout all sessions**. An access token that is out already works for up to 6 more minutes.
- **Who signed in, and who failed:** realm `helitrack` → Events.

Keycloak reads `infra/keycloak/helitrack-realm.json` only if the realm does not exist. To apply a later change of the file, make the same change in the console. Or start again with an empty user database. **This deletes all users and their roles:**

```bash
docker compose stop keycloak
docker compose exec -T postgres psql -U postgres -c 'DROP DATABASE keycloak'
docker compose up --wait
```

## Another address
The address of the sign-in service is in every token, so all of these must have the same one: `KC_HOSTNAME` in `compose.yaml`, `authority` in `frontend/public/sign-in.json`, and `HELITRACK_SIGN_IN_ISSUER` for the backend. The address of the page is in the realm file (`redirectUris`, `webOrigins`, `post.logout.redirect.uris`).

## Check
```bash
cd backend && ./mvnw -B test -Dtest=NothingAnswersWithoutTokenTest
```

This starts the server and asks every endpoint and every WebSocket destination with 11 kinds of invalid credentials.
