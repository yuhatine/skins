#!/usr/bin/env bash
# Headless purpur smoke test (unified harness).
set -euo pipefail
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-server.sh" purpur "${1:-}"
