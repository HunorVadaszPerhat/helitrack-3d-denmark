#!/usr/bin/env bash
# Creates somebody who may sign in to HeliTrack, or gives a new start to somebody who has lost the
# password or the phone (Sub-Task 3.6.1). Prints a password that works once: at the first sign-in,
# the user chooses a new one and sets up the one-time code. Everybody has one role (Sub-Task 3.6.2):
# observer, operator, supervisor, investigator, administrator or auditor.
#
# Usage: infra/scripts/create-user.sh NAME ROLE          # Everybody sees this name in the log
#        infra/scripts/create-user.sh NAME --role ROLE   # Another role, in place of the old one
#        infra/scripts/create-user.sh NAME --reset       # New password and code, same role

set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

roles="observer operator supervisor investigator administrator auditor"
name="${1:-}"
case "${2:-}" in
  --reset) mode=reset role="" ;;
  --role) mode=role role="${3:-}" ;;
  *) mode=create role="${2:-}" ;;
esac
if [[ ! "${name}" =~ ^[a-z0-9][a-z0-9._-]{2,63}$ ]] ||
  [[ "${mode}" != reset && ! " ${roles} " == *" ${role:-none} "* ]]; then
  sed -n '7,9s/^# //p' "${BASH_SOURCE[0]}" >&2
  echo "The name has 3 to 64 small letters, digits, dots, dashes or underscores." >&2
  echo "The role is one of: ${roles}." >&2
  exit 2
fi
password="$(openssl rand -base64 15)"

# The passwords go through standard input, so they are in no list of processes on this computer.
{
  printf 'name=%q mode=%q role=%q roles=%q password=%q\n' \
    "${name}" "${mode}" "${role}" "${roles}" "${password}"
  cat <<'EOS'
set -euo pipefail
kcadm() { /opt/keycloak/bin/kcadm.sh "$@" --config /tmp/kcadm.$$; }
trap 'rm -f /tmp/kcadm.$$' EXIT
KC_CLI_PASSWORD="$(< /run/secrets/keycloak_admin_password)" \
  kcadm config credentials --server http://127.0.0.1:8080 --realm master --user admin 2>/dev/null
find_user() { kcadm get users -r helitrack -q "username=${name}" -q exact=true --fields id --format csv --noquotes; }

if [[ -n "${role}" ]] && ! kcadm get "roles/${role}" -r helitrack >/dev/null 2>&1; then
  echo "The sign-in service does not know the role ${role}. It was set up by an older version," >&2
  echo "see docs/runbooks/roles.md, \"After pulling this version\"." >&2
  exit 1
fi
id="$(find_user)"
if [[ "${mode}" == create ]]; then
  [[ -z "${id}" ]] || { echo "${name} exists already. Add --reset for a new password, or --role for another role." >&2; exit 1; }
  kcadm create users -r helitrack -s "username=${name}" -s enabled=true 2>/dev/null
  id="$(find_user)"
else
  [[ -n "${id}" ]] || { echo "There is no user ${name}." >&2; exit 1; }
fi
if [[ "${mode}" == role ]]; then
  # The old role goes first: somebody with two of them would have none.
  held="$(kcadm get "users/${id}/role-mappings/realm" -r helitrack --fields name --format csv --noquotes)"
  for each in ${held}; do
    if [[ " ${roles} " == *" ${each} "* ]]; then
      kcadm remove-roles -r helitrack --uid "${id}" --rolename "${each}"
    fi
  done
fi
if [[ -n "${role}" ]]; then
  kcadm add-roles -r helitrack --uid "${id}" --rolename "${role}"
fi
if [[ "${mode}" == reset ]]; then
  for credential in $(kcadm get "users/${id}/credentials" -r helitrack --fields id --format csv --noquotes); do
    kcadm delete "users/${id}/credentials/${credential}" -r helitrack
  done
fi
if [[ "${mode}" != create ]]; then
  kcadm create "users/${id}/logout" -r helitrack
fi
if [[ "${mode}" != role ]]; then
  printf '{"type":"password","temporary":true,"value":"%s"}' "${password}" |
    kcadm update "users/${id}/reset-password" -r helitrack -f -
fi
EOS
} | docker compose exec -T keycloak bash -s

if [[ "${mode}" == role ]]; then
  echo "${name} is now ${role}, and has to sign in again. An access token that is out already keeps"
  echo "the old role for up to 6 minutes."
  exit
fi
echo "User name:          ${name}"
echo "Password for once:  ${password}"
