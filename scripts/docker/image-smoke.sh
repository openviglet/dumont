#!/usr/bin/env sh
# Smoke test for a built Dumont image (D386): runs DumImageProbe inside it, with the image's own
# launcher and loader path, so a class a plugin calls but the image does not ship fails here and
# not in a user's run. Unit tests cannot catch that: Maven gives them the whole dependency tree.
#
# Usage: scripts/docker/image-smoke.sh <image> [--require-ocr]
#   --require-ocr  fail when the image has no tesseract binary, instead of skipping the OCR check
set -eu

if [ $# -lt 1 ]; then
  echo "usage: $0 <image> [--require-ocr]" >&2
  exit 2
fi
image="$1"
shift

docker run --rm --entrypoint sh "$image" -c \
  'exec java -Djava.awt.headless=true -Dloader.path="${LOADER_PATH}" \
     -Dloader.main=com.viglet.dumont.connector.probe.DumImageProbe -jar /app/app.jar "$@"' \
  probe "$@"
