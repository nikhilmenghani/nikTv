#!/usr/bin/env bash
set -euo pipefail
mkdir -p build/ci-diagnostics
chmod +x ./gradlew
# Only build repositories can be contacted while preparing dependencies. This invokes no tests/app.
./gradlew -I tools/ci-unit.init.gradle :app:prefetchCiTestRuntime \
    -PskipLocalGithubToken=true -PskipLocalCricketConfiguration=true
# Gradle's cache-lock handoff uses local sockets. A daemon in the host network namespace
# cannot answer an isolated daemon's lock-owner notification, even with a shared filesystem.
# Release its journal/artifact locks before the namespace boundary instead of relaxing isolation.
./gradlew --stop
runner_uid="$(id -u)"
runner_gid="$(id -g)"
# A fresh Gradle process cannot delegate work to an existing network-enabled daemon.
timeout --signal=TERM --kill-after=20s 8m \
    sudo --preserve-env=HOME,JAVA_HOME,GRADLE_USER_HOME,ANDROID_HOME,ANDROID_SDK_ROOT,ORG_GRADLE_PROJECT_niktvVersionName,ORG_GRADLE_PROJECT_niktvVersionCode \
    unshare --net -- bash tools/ci-loopback-only.sh "$runner_uid" "$runner_gid" \
    ./gradlew --offline --no-daemon -I tools/ci-unit.init.gradle \
    :app:testDebugUnitTest -PskipLocalGithubToken=true -PskipLocalCricketConfiguration=true \
    > build/ci-diagnostics/unit-tests.log 2>&1 &
build_pid=$!
elapsed=0
printed=0
while kill -0 "$build_pid" 2>/dev/null; do
    sleep 30
    elapsed=$((elapsed + 30))
    lines=$(wc -l < build/ci-diagnostics/unit-tests.log)
    if (( lines > printed )); then sed -n "$((printed + 1)),${lines}p" build/ci-diagnostics/unit-tests.log; printed=$lines; fi
    if (( elapsed >= 180 && elapsed % 60 == 0 )); then
        while read -r worker_pid; do
            [[ -z "$worker_pid" ]] && continue
            echo "Capturing test worker $worker_pid at ${elapsed}s"
            timeout 15s jcmd "$worker_pid" Thread.print > "build/ci-diagnostics/worker-${worker_pid}-${elapsed}.txt" 2>&1 || true
        done < <(jps -l | awk '/GradleWorkerMain/ {print $1}')
    fi
done
result=0
wait "$build_pid" || result=$?
sed -n "$((printed + 1)),\$p" build/ci-diagnostics/unit-tests.log
exit "$result"
