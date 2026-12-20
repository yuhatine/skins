#!/usr/bin/env bash
# Headless leaf smoke test (unified harness).
set -euo pipefail
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-server.sh" leaf "${1:-}"
