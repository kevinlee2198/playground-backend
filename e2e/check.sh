#!/bin/bash
KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:18081}"
KEYCLOAK_REALM="${KEYCLOAK_REALM:-e2e}"
KEYCLOAK_ADMIN_USERNAME="${KEYCLOAK_ADMIN_USERNAME:-admin}"
KEYCLOAK_ADMIN_PASSWORD="${KEYCLOAK_ADMIN_PASSWORD:-e2e-throwaway-admin}"
API_SERVER_URL="${API_SERVER_URL:-http://localhost:18080}"

random() { od -An -N8 -tx1 /dev/urandom | tr -d ' \n'; }
username="check_$(random)"
password="$(random)"

request() {
  step="$1" expected="$2"
  shift 2
  answer="$(curl -s --max-time 10 -w '\n%{http_code}' "$@")"
  status="${answer##*$'\n'}"
  body="${answer%$'\n'*}"
  [ "$status" = "$expected" ] || fail
}
fail() { echo "$step: failed (HTTP $status)"; exit 1; }
access_token() { sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p' <<< "$body"; }

request "admin token" 200 --retry 15 --retry-delay 2 --retry-max-time 30 --retry-connrefused \
  "$KEYCLOAK_URL/realms/master/protocol/openid-connect/token" \
  -d grant_type=password -d client_id=admin-cli \
  --data-urlencode "username=$KEYCLOAK_ADMIN_USERNAME" --data-urlencode "password=$KEYCLOAK_ADMIN_PASSWORD"
echo "admin token: ok"

request "new person" 201 "$KEYCLOAK_URL/admin/realms/$KEYCLOAK_REALM/users" \
  -H "Authorization: Bearer $(access_token)" -H 'Content-Type: application/json' \
  -d "{\"username\":\"$username\",\"email\":\"$username@example.com\",\"emailVerified\":true,
       \"firstName\":\"Check\",\"lastName\":\"Person\",\"enabled\":true,
       \"credentials\":[{\"type\":\"password\",\"value\":\"$password\",\"temporary\":false}]}"
echo "new person: ok"

request "her token" 200 "$KEYCLOAK_URL/realms/$KEYCLOAK_REALM/protocol/openid-connect/token" \
  -d grant_type=password -d client_id=e2e-setup -d "username=$username" -d "password=$password"
echo "her token: ok"

token=$(access_token)
request "her birth date" 200 "$API_SERVER_URL/graphql" \
  -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
  -d '{"query":"mutation { openAccount(input: { birthDate: \"1990-05-15\" }) { ... on OpenAccountResponse { account { state } } } }"}'
[[ "$body" == *'"ACTIVE"'* ]] || fail
echo "her birth date: ok"

request "her account" 200 "$API_SERVER_URL/graphql" \
  -H "Authorization: Bearer $token" -H 'Content-Type: application/json' \
  -d '{"query":"{ me { username } }"}'
[[ "$body" == *"\"$username\""* ]] || fail
echo "her account: ok"

echo "The stack works."
