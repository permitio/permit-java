#!/usr/bin/env bash
# pdp.sh up | logs | down runs the PDP container of a live test on 127.0.0.1:7766.
#
# up reads PDP_IMAGE, PERMIT_LIVE_API_URL and PERMIT_LIVE_ENV_API_KEY, and waits until the PDP is
# healthy, for at most PDP_HEALTH_TIMEOUT seconds (300), or until Permit has refused the key 10
# times. A container that fails stays for logs, so always run down.
#
# The key goes to docker by name, so it is on no command line. Output of docker and the PDP is
# printed with workflow commands stopped.
set -euo pipefail

name=permit-live-pdp
token=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')

fail() {
  echo "::error title=PDP::$*"
  exit 2
}

quoted() {
  local status=0
  echo "::stop-commands::$token"
  "$@" 2>&1 || status=$?
  echo "::$token::"
  return "$status"
}

print_log() {
  local log
  log=$(docker logs "$name" 2>&1) || return
  # up asks for the health every 2 seconds. A failure is worth a line only if its reason is new.
  awk '
    /"GET \/(healthy|ready)[ ?]/ { next }
    /Health check failed: / {
      reason = substr($0, index($0, "Health check failed: "))
      if (reason == last) next
      last = reason
    }
    { print }' <<<"$log"
}

# The PDP starts again about once a second after a refusal, so a new key has 10 seconds to work.
key_refused() {
  local count
  count=$(docker logs "$name" 2>&1 | grep -c 'An invalid API key was specified') || true
  ((count >= 10))
}

up() {
  local image=${PDP_IMAGE:-} limit=${PDP_HEALTH_TIMEOUT:-300} state status
  [[ $image =~ ^[a-z0-9][a-z0-9._/-]*:[A-Za-z0-9._-]+(@sha256:[0-9a-f]{64})?$ ]] ||
    fail "PDP_IMAGE must be an image with a tag."
  [[ -n ${PERMIT_LIVE_ENV_API_KEY:-} ]] || fail "PERMIT_LIVE_ENV_API_KEY is not set."
  [[ -n ${PERMIT_LIVE_API_URL:-} ]] || fail "PERMIT_LIVE_API_URL is not set."
  [[ $limit =~ ^[1-9][0-9]{0,3}$ ]] || fail "PDP_HEALTH_TIMEOUT must be a number of seconds."

  quoted docker pull --quiet "$image" || fail "docker could not pull $image."
  # A tag can move. The digest says which image ran.
  quoted docker image inspect --format '{{join .RepoDigests " "}}' "$image" ||
    fail "docker could not inspect $image."
  export PDP_API_KEY=$PERMIT_LIVE_ENV_API_KEY PDP_CONTROL_PLANE=$PERMIT_LIVE_API_URL
  quoted docker run --detach --name "$name" --publish 127.0.0.1:7766:7000 \
    --env PDP_API_KEY --env PDP_CONTROL_PLANE "$image" || fail "docker could not start $image."

  local deadline=$((SECONDS + limit))
  while ((SECONDS <= deadline)); do
    state=$(docker container inspect --format '{{.State.Status}}' "$name") || state=missing
    [[ $state == running ]] || fail "The PDP container is ${state//[^a-z]/}, not running."
    status=$(curl --silent --output /dev/null --max-time 5 --write-out '%{http_code}' \
      http://127.0.0.1:7766/healthy) || status=000
    if [[ $status == 200 ]]; then
      echo "The PDP is healthy."
      return
    fi
    if key_refused; then
      fail "Permit refused the API key in PERMIT_LIVE_ENV_API_KEY."
    fi
    sleep 2
  done
  fail "The PDP was not healthy after $limit seconds. Its log (pdp.sh logs) says why."
}

down() {
  local output
  if ! output=$(docker rm --force "$name" 2>&1) && [[ $output != *"No such container"* ]]; then
    fail "docker could not remove the PDP container."
  fi
}

case "${1:-}" in
up) up ;;
logs) quoted print_log || fail "docker has no log of the PDP container." ;;
down) down ;;
*) fail "Usage: pdp.sh up | logs | down" ;;
esac
