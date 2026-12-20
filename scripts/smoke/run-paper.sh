#!/usr/bin/env bash
# Headless Paper smoke test (unified harness).
set -euo pipefail
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-server.sh" paper "${1:-1.21.11}"
