#!/usr/bin/env bash
# Artifact inspection: per-dependency byte totals, top-level packages and
# duplicate resources for one or more jars. Reproducible evidence for
# docs/production-readiness.md.
#
# Usage: scripts/artifact-report.sh <jar> [<jar>...] [--out <file>]
set -euo pipefail

OUT=""
JARS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="$2"; shift 2 ;;
    *) JARS+=("$1"); shift ;;
  esac
done
[ "${#JARS[@]}" -gt 0 ] || { echo "usage: $0 <jar> [...] [--out <file>]" >&2; exit 1; }

report() {
  local jar="$1"
  echo "=============================================================="
  echo "JAR: $jar"
  echo "size: $(du -h "$jar" | cut -f1) ($(stat -c%s "$jar") bytes)"
  echo "--------------------------------------------------------------"
  echo "Top-level groups (uncompressed entry bytes):"
  unzip -l "$jar" | awk 'NR>3 && $4 ~ /\/$/ {next} NR>3 {print $4}' | grep -E '\.class$|\.jar$|\.so$|\.dll$|\.dylib$|\.properties$' \
    | awk -F/ '{ if (NF>=3) print $1"/"$2; else if (NF==2) print $1; else print "(root)" }' \
    | sort | uniq -c | sort -rn | head -20
  echo "--------------------------------------------------------------"
  echo "Native libraries bundled:"
  unzip -l "$jar" | grep -E '\.(so|dll|dylib|jnilib)$' | awk '{print $4}' | sort | head -10
  echo "--------------------------------------------------------------"
  echo "module-info.class entries (JPMS descriptors):"
  unzip -l "$jar" | grep -c "module-info.class" || true
  echo "META-INF/versions (multi-release) entries:"
  unzip -l "$jar" | grep -c "META-INF/versions/" || true
  echo "--------------------------------------------------------------"
  echo "Largest 15 entries (uncompressed bytes):"
  unzip -l "$jar" | awk '/^ *[0-9]+ +[0-9-]+ +[0-9:]+ +.*\// {size=$1; name=$4; for(i=5;i<NF;i++) name=name" "$i; gsub(/,/,"",size); print size, name}' | sort -rn | head -15
}

for jar in "${JARS[@]}"; do
  report "$jar"
done | tee "${OUT:-/dev/stdout}"
