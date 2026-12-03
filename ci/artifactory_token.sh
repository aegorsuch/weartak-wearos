#!/bin/sh
# Source this file, then call artifactory_token_exchange.
# Same request/export contract as the shared devsecops token template, with a
# bounded total deadline and secret-free timing diagnostics. Per-request limits
# are passed as curl options, so the caller's ~/.curlrc is never modified.

artifactory_token_exchange() {
  if [ -n "${CI_JOB_ARTIFACTORY_TOKEN:-}" ]; then
    return 0
  fi

  ate_url="${ARTIFACTORY_TOKEN_SERVICE_URL:-http://artifactory-token-service:8000/v1/create-token}"
  ate_connect="${ARTIFACTORY_TOKEN_CONNECT_TIMEOUT:-10}"
  ate_max="${ARTIFACTORY_TOKEN_MAX_TIME:-90}"
  ate_deadline="${ARTIFACTORY_TOKEN_DEADLINE:-180}"
  ate_step="${ARTIFACTORY_TOKEN_BACKOFF_STEP:-5}"
  ate_start="$(date +%s)"
  ate_body="$(mktemp)" || return 1
  ate_attempt=0

  while :; do
    ate_attempt=$((ate_attempt + 1))
    ate_remaining=$((ate_deadline - ($(date +%s) - ate_start)))
    if [ "$ate_remaining" -le 0 ]; then
      echo "Token exchange failed: ${ate_deadline}s deadline exhausted after $((ate_attempt - 1)) attempt(s)"
      rm -f "$ate_body"
      return 1
    fi
    ate_limit="$ate_max"
    if [ "$ate_remaining" -lt "$ate_limit" ]; then
      ate_limit="$ate_remaining"
    fi

    ate_rc=0
    ate_metrics="$(curl --silent --show-error --fail \
      --connect-timeout "$ate_connect" --max-time "$ate_limit" \
      -o "$ate_body" \
      -w 'dns=%{time_namelookup}s connect=%{time_connect}s first_byte=%{time_starttransfer}s total=%{time_total}s http=%{http_code}' \
      -X POST "$ate_url" \
      -d "CI_JOB_JWT=${TPC_ATS_JWT}" \
      -d "TRIGGER_PROJECT_ID=${ARTIFACTORY_TOKEN_SERVICE_PROJECT_ID}" \
      -d "READ_API_TOKEN=${ARTIFACTORY_TOKEN_SERVICE_READ_API_TOKEN}" \
      -d "TRIGGER_REF=${ARTIFACTORY_TOKEN_SERVICE_REF}" \
      -d "TRIGGER_TOKEN=${ARTIFACTORY_TOKEN_SERVICE_TRIGGER_TOKEN}")" || ate_rc=$?
    echo "Token exchange attempt ${ate_attempt} (limit ${ate_limit}s): curl_exit=${ate_rc} ${ate_metrics}"

    if [ "$ate_rc" -eq 0 ]; then
      ate_token="$(jq -r '.access_token // empty' "$ate_body" 2>/dev/null)"
      if [ -n "$ate_token" ] && [ "$ate_token" != "null" ]; then
        rm -f "$ate_body"
        CI_JOB_ARTIFACTORY_TOKEN="$ate_token"
        export CI_JOB_ARTIFACTORY_TOKEN
        unset ate_token
        echo 'Token exchange successful'
        return 0
      fi
      echo 'Token exchange response had no access_token'
    fi

    if [ "$ate_attempt" -ge 6 ]; then
      echo "Token exchange failed after ${ate_attempt} attempts; verify artifacts access and try again"
      rm -f "$ate_body"
      return 1
    fi
    ate_wait=$((ate_attempt * ate_step))
    ate_remaining=$((ate_deadline - ($(date +%s) - ate_start)))
    if [ "$ate_wait" -ge "$ate_remaining" ]; then
      echo "Token exchange failed: ${ate_deadline}s deadline leaves no time to retry"
      rm -f "$ate_body"
      return 1
    fi
    echo "Token exchange failed, retrying in ${ate_wait}s"
    sleep "$ate_wait"
  done
}
