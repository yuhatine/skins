#!/usr/bin/env bash
# Headless Folia smoke test (unified harness).
set -euo pipefail
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-server.sh" folia "${1:-1.21.11}"
