#!/bin/sh
set -eu

output="$(mktemp)"
trap 'rm -f "$output"' EXIT

expect_rejection() {
    if "$@" >"$output" 2>&1; then
        echo "ERROR: Endpoint CI Dev version guard accepted an invalid invocation."
        exit 1
    fi
    if ! grep -Fq "Endpoint CI Dev version override is restricted" "$output"; then
        cat "$output"
        echo "ERROR: Endpoint CI Dev version guard failed for an unexpected reason."
        exit 1
    fi
}

expect_rejection ./gradlew --no-daemon --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process \
    -PweartakEndpointCiDevVersionCode=680 :app:assembleRelease --dry-run
expect_rejection env CI_COMMIT_BRANCH=invalid \
    ./gradlew --no-daemon --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process \
    -PweartakEndpointCiDevVersionCode=680 :app:assembleDebug --dry-run
expect_rejection ./gradlew --no-daemon --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process \
    -PweartakEndpointCiDevVersionCode=679 :app:assembleDebug --dry-run
