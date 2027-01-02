#!/bin/bash
# Runs Gradle, and tries again after a while if the only trouble was a server that sent a library too slowly or not at all.
# Everything it says also goes to build.log.
set -o pipefail
for wait in 30 60 120 0; do
  gradle "$@" --console=plain 2>&1 | tee last.log
  result=$?
  if [ $result -eq 0 ] || [ $wait -eq 0 ] || ! grep -qE 'status code (429|50[0-9])|Failed to fetch maven artifact|Could not (GET|HEAD) ' last.log; then break; fi
  echo "A download failed. Trying again in $wait seconds."
  sleep $wait
done
cat last.log >> build.log
exit $result
