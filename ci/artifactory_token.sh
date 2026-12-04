#!/bin/sh
# Source this file, then call artifactory_token_exchange.
# Same request/export contract as the shared devsecops token template, with a
# bounded total deadline and secret-free timing diagnostics. Per-request limits
# are passed as curl options. Ignore ~/.curlrc during this exchange so its
# retry or output options cannot defeat the deadline or leak credentials.

artifactory_token_exchange() {
  if [ -n "${CI_JOB_ARTIFACTORY_TOKEN:-}" ]; then
    return 0
  fi

  ate_token="$(artifactory_token_request)" || return 1
  CI_JOB_ARTIFACTORY_TOKEN="$ate_token"
  export CI_JOB_ARTIFACTORY_TOKEN
  unset ate_token
  echo 'Token exchange successful'
}

artifactory_token_request() (
  ate_url="${ARTIFACTORY_TOKEN_SERVICE_URL:-http://artifactory-token-service:8000/v1/create-token}"
  # Never send pod-local token requests to an inherited proxy. Leave curl's
  # environment-based routing intact for explicitly configured remote services.
  set --
  case "$ate_url" in
    http://*|https://*)
      ate_authority="${ate_url#*://}"
      ate_authority="${ate_authority%%[/?#]*}"
      case "$ate_authority" in
        *@*) ;;
        artifactory-token-service|artifactory-token-service:*) set -- --noproxy artifactory-token-service ;;
        localhost|localhost:*) set -- --noproxy localhost ;;
        127.0.0.1|127.0.0.1:*) set -- --noproxy 127.0.0.1 ;;
        '[::1]'|'[::1]':*) set -- --noproxy ::1 ;;
      esac
      ;;
  esac
  ate_connect="${ARTIFACTORY_TOKEN_CONNECT_TIMEOUT-10}"
  ate_max="${ARTIFACTORY_TOKEN_MAX_TIME-90}"
  ate_deadline="${ARTIFACTORY_TOKEN_DEADLINE-180}"
  ate_step="${ARTIFACTORY_TOKEN_BACKOFF_STEP-5}"
  for ate_setting in "$ate_connect" "$ate_max" "$ate_deadline"; do
    case "$ate_setting" in
      ''|0*|*[!0-9]*) echo 'Token exchange timeout settings must be positive integers' >&2; return 1 ;;
    esac
    if [ "${#ate_setting}" -gt 5 ] || [ "$ate_setting" -gt 86400 ]; then
      echo 'Token exchange timeout settings must not exceed 86400 seconds' >&2
      return 1
    fi
  done
  if [ "$ate_connect" -gt 10 ] || [ "$ate_max" -gt 90 ] || [ "$ate_deadline" -gt 180 ]; then
    echo 'Token exchange limits cannot exceed 10s connect, 90s request, or 180s total' >&2
    return 1
  fi
  case "$ate_step" in
    0) ;;
    ''|0*|*[!0-9]*) echo 'Token exchange backoff must be a nonnegative integer' >&2; return 1 ;;
  esac
  if [ "${#ate_step}" -gt 5 ] || [ "$ate_step" -gt 86400 ]; then
    echo 'Token exchange backoff must not exceed 86400 seconds' >&2
    return 1
  fi

  ate_route=inherited
  ate_jwt=absent
  ate_config=incomplete
  ate_proxy_env=absent
  ate_no_proxy_env=absent
  if [ "$#" -ne 0 ]; then ate_route=direct; fi
  if [ -n "${TPC_ATS_JWT:-}" ]; then ate_jwt=present; fi
  if [ -n "${ARTIFACTORY_TOKEN_SERVICE_PROJECT_ID:-}" ] &&
     [ -n "${ARTIFACTORY_TOKEN_SERVICE_READ_API_TOKEN:-}" ] &&
     [ -n "${ARTIFACTORY_TOKEN_SERVICE_REF:-}" ] &&
     [ -n "${ARTIFACTORY_TOKEN_SERVICE_TRIGGER_TOKEN:-}" ]; then
    ate_config=complete
  fi
  if [ -n "${http_proxy:-}${https_proxy:-}${HTTPS_PROXY:-}${all_proxy:-}${ALL_PROXY:-}" ]; then
    ate_proxy_env=present
  fi
  if [ -n "${no_proxy:-}${NO_PROXY:-}" ]; then ate_no_proxy_env=present; fi
  printf 'Token exchange preflight: route=%s jwt=%s trigger_config=%s proxy_env=%s no_proxy_env=%s\n' \
    "$ate_route" "$ate_jwt" "$ate_config" "$ate_proxy_env" "$ate_no_proxy_env" >&2

  ate_start="$(date +%s)"
  ate_body="$(mktemp)" || return 1
  trap 'rm -f "$ate_body"' EXIT
  trap 'exit 1' HUP INT TERM
  ate_attempt=0

  while :; do
    ate_attempt=$((ate_attempt + 1))
    ate_remaining=$((ate_deadline - ($(date +%s) - ate_start)))
    if [ "$ate_remaining" -le 0 ]; then
      echo "Token exchange failed: ${ate_deadline}s deadline exhausted after $((ate_attempt - 1)) attempt(s)" >&2
      return 1
    fi
    ate_limit="$ate_max"
    if [ "$ate_remaining" -lt "$ate_limit" ]; then
      ate_limit="$ate_remaining"
    fi

    ate_rc=0
    ate_metrics="$(curl --disable "$@" --silent --show-error --fail --retry 0 \
      --connect-timeout "$ate_connect" --max-time "$ate_limit" \
      -o "$ate_body" \
      -w 'dns=%{time_namelookup}s connect=%{time_connect}s first_byte=%{time_starttransfer}s total=%{time_total}s http=%{http_code}' \
      -X POST "$ate_url" \
      -d "CI_JOB_JWT=${TPC_ATS_JWT}" \
      -d "TRIGGER_PROJECT_ID=${ARTIFACTORY_TOKEN_SERVICE_PROJECT_ID}" \
      -d "READ_API_TOKEN=${ARTIFACTORY_TOKEN_SERVICE_READ_API_TOKEN}" \
      -d "TRIGGER_REF=${ARTIFACTORY_TOKEN_SERVICE_REF}" \
      -d "TRIGGER_TOKEN=${ARTIFACTORY_TOKEN_SERVICE_TRIGGER_TOKEN}")" || ate_rc=$?
    echo "Token exchange attempt ${ate_attempt} (limit ${ate_limit}s): curl_exit=${ate_rc} ${ate_metrics}" >&2

    if [ "$ate_rc" -eq 0 ]; then
      ate_token="$(jq -r '.access_token // empty' "$ate_body" 2>/dev/null)"
      if [ -n "$ate_token" ] && [ "$ate_token" != "null" ]; then
        printf '%s' "$ate_token"
        return 0
      fi
      echo 'Token exchange response had no access_token' >&2
    fi

    if [ "$ate_attempt" -ge 6 ]; then
      echo "Token exchange failed after ${ate_attempt} attempts; verify artifacts access and try again" >&2
      return 1
    fi
    ate_wait=$((ate_attempt * ate_step))
    ate_remaining=$((ate_deadline - ($(date +%s) - ate_start)))
    if [ "$ate_wait" -ge "$ate_remaining" ]; then
      echo "Token exchange failed: ${ate_deadline}s deadline leaves no time to retry" >&2
      return 1
    fi
    echo "Token exchange failed, retrying in ${ate_wait}s" >&2
    sleep "$ate_wait"
  done
)
