#!/usr/bin/env bash
# Prints an access token for the API (Sub-Task 3.6.1). You sign in with your browser.
#
#   TOKEN=$(infra/scripts/get-token.sh)
#   curl -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/tracks
#
# The token works for 5 minutes, and is not stored anywhere. It gives access to all that you may see
# and do, so do not paste it into a message or a file.
set -euo pipefail

ISSUER="${HELITRACK_SIGN_IN_ISSUER:-http://127.0.0.1:8081/realms/helitrack}"
ENDPOINTS="${ISSUER}/protocol/openid-connect"
CLIENT=helitrack-terminal

field() { python3 -c 'import json, sys; print(json.load(sys.stdin).get(sys.argv[1], ""))' "$1"; }
base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# PKCE: only the process that has asked can fetch the token.
verifier=$(openssl rand 32 | base64url)
challenge=$(printf '%s' "${verifier}" | openssl dgst -sha256 -binary | base64url)

started=$(curl -sS --fail-with-body "${ENDPOINTS}/auth/device" \
  -d client_id="${CLIENT}" -d scope=openid \
  -d code_challenge="${challenge}" -d code_challenge_method=S256) || {
  echo "The sign-in service did not answer as expected: ${started:-nothing}" >&2
  exit 1
}
device_code=$(field device_code <<<"${started}")
wait_s=$(field interval <<<"${started}")
{
  echo "Open this address, sign in, and confirm:"
  echo "  $(field verification_uri_complete <<<"${started}")"
  echo "The page must show the code $(field user_code <<<"${started}")"
} >&2

while true; do
  sleep "${wait_s}"
  # The secrets go through standard input, so that the list of processes does not show them.
  answer=$(curl -sS "${ENDPOINTS}/token" -d @- <<EOF
grant_type=urn:ietf:params:oauth:grant-type:device_code&client_id=${CLIENT}&device_code=${device_code}&code_verifier=${verifier}
EOF
  )
  case "$(field error <<<"${answer}")" in
    "") break ;;
    authorization_pending) ;;
    slow_down) wait_s=$((wait_s + 5)) ;;
    *)
      echo "No token: $(field error_description <<<"${answer}")" >&2
      exit 1
      ;;
  esac
done
field access_token <<<"${answer}"
