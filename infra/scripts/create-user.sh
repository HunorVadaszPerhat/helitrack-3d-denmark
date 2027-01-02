#!/usr/bin/env bash
# Creates somebody who may sign in to HeliTrack, or gives a new start to somebody who has lost the
# password or the phone (Sub-Task 3.6.1). Prints a password that works once: at the first sign-in,
# the user chooses a new one and sets up the one-time code.
#
# Usage: infra/scripts/create-user.sh NAME            # Everybody sees this name in the log
#        infra/scripts/create-user.sh NAME --reset    # Also ends all sessions of this user

set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

name="${1:-}"
mode="${2:-create}"
if [[ ! "${name}" =~ ^[a-z0-9][a-z0-9._-]{2,63}$ || ! "${mode}" =~ ^(create|--reset)$ ]]; then
  sed -n '6,7s/^# //p' "${BASH_SOURCE[0]}" >&2
  echo "The name has 3 to 64 small letters, digits, dots, dashes or underscores." >&2
  exit 2
fi
password="$(openssl rand -base64 15)"

# The passwords go through standard input, so they are in no list of processes on this computer.
{
  printf 'name=%q mode=%q password=%q\n' "${name}" "${mode}" "${password}"
  cat <<'EOS'
set -euo pipefail
kcadm() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.$$; }
trap 'rm -f /tmp/kcadm.$$' EXIT
KC_CLI_PASSWORD="$(< /run/secrets/keycloak_admin_password)" \
  kcadm config credentials --server http://127.0.0.1:8080 --realm master --user admin 2>/dev/null
find_user() { kcadm get users -r helitrack -q "username=${name}" -q exact=true --fields id --format csv --noquotes; }

id="$(find_user)"
if [[ "${mode}" == create ]]; then
  [[ -z "${id}" ]] || { echo "${name} exists already. For a new password, add --reset." >&2; exit 1; }
  kcadm create users -r helitrack -s "username=${name}" -s enabled=true 2>/dev/null
  id="$(find_user)"
else
  [[ -n "${id}" ]] || { echo "There is no user ${name}." >&2; exit 1; }
  for credential in $(kcadm get "users/${id}/credentials" -r helitrack --fields id --format csv --noquotes); do
    kcadm delete "users/${id}/credentials/${credential}" -r helitrack
  done
  kcadm create "users/${id}/logout" -r helitrack
fi
printf '{"type":"password","temporary":true,"value":"%s"}' "${password}" |
  kcadm update "users/${id}/reset-password" -r helitrack -f -
EOS
} | docker compose exec -T keycloak bash -s

echo "User name:          ${name}"
echo "Password for once:  ${password}"
