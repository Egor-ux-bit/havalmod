#!/usr/bin/env sh
set -e
if [ -n "$API_HOST" ]; then
  printf 'window.API_BASE = "https://%s";\n' "$API_HOST" > site/config.js
fi
