#!/usr/bin/env bash
# Headless Folia smoke test (same harness as run-paper.sh, server project = folia).
set -euo pipefail
export SERVER_PROJECT=folia
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/run-paper.sh" "${1:-1.21.11}"
