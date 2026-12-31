#!/usr/bin/env bash
# Fails if a test is disabled or focused, or if a build skips the tests.
#
#   ./scripts/check-no-disabled-tests.sh [directory]     (default: this repository)
#
# Escape hatch, to be justified in review: a line that contains "guard-allow: <reason>" is accepted, for example
#   RUN mvn -B package -DskipTests # guard-allow: the tests run in CI
set -euo pipefail

cd "${1:-"$(dirname "${BASH_SOURCE[0]}")/.."}"

readonly ALLOW='guard-allow:[[:space:]]*[[:alnum:]]'
readonly JAVA='@([[:alnum:]_.]+\.)?(Disabled|Ignore([^[:alnum:]_]|$))|assumeTrue\([[:space:]]*false|assumeFalse\([[:space:]]*true'
readonly FRONTEND='(^|[^[:alnum:]_.])((it|describe|test|suite)(\.[[:alnum:]]+)*\.(skip|only)([^[:alnum:]_]|$)|(xit|xdescribe|xtest)[[:space:]]*\()'
readonly BUILD='-DskipTests|-Dmaven\.test\.skip|<skipTests>|<maven\.test\.skip>'

violations=0
exceptions=0

# Prints the files that match the given find expression, separated by NUL.
files() {
  find . \( -name .git -o -name node_modules -o -name target -o -name .next -o -name dist -o -name build \) -prune \
    -o -type f \( "$@" \) -print0
}

# check <label> <forbidden pattern> <find expression...>
check() {
  local label=$1 pattern=$2 list matches='' allowed='' refused='' count
  shift 2
  list=$(mktemp)
  files "$@" > "$list"
  count=$(tr -dc '\0' < "$list" | wc -c | tr -d ' ')
  # A guard that looks at nothing must not pass.
  if [ "$count" -eq 0 ]; then
    echo "ERROR: no file to check for: $label" >&2
    rm -f "$list"
    exit 2
  fi
  while IFS= read -r -d '' file; do
    local status=0 found
    found=$(grep -nHE -e "$pattern" -- "$file") || status=$?
    # 1 means no match; anything above is an error.
    [ "$status" -le 1 ] || { rm -f "$list"; exit "$status"; }
    [ -z "$found" ] || matches+="${found}"$'\n'
  done < "$list"
  rm -f "$list"

  if [ -n "$matches" ]; then
    allowed=$(printf '%s' "$matches" | grep -E -e "$ALLOW" || true)
    refused=$(printf '%s' "$matches" | grep -vE -e "$ALLOW" || true)
  fi
  if [ -n "$allowed" ]; then
    echo "Allowed ($label):"
    printf '%s\n' "$allowed" | sed 's|^\./|  |'
    exceptions=$((exceptions + $(printf '%s\n' "$allowed" | wc -l)))
  fi
  if [ -n "$refused" ]; then
    echo "FORBIDDEN ($label):" >&2
    printf '%s\n' "$refused" | sed 's|^\./|  |' >&2
    violations=$((violations + $(printf '%s\n' "$refused" | wc -l)))
  fi
  echo "Checked $count file(s): $label"
}

check "disabled Java tests" "$JAVA" \
  -path './backend/src/test/*' -name '*.java'

check "skipped or focused frontend tests" "$FRONTEND" \
  -path './frontend/*' \( -name '*.test.ts' -o -name '*.test.tsx' -o -name '*.test.js' -o -name '*.test.jsx' \
  -o -name '*.spec.ts' -o -name '*.spec.tsx' -o -name '*.spec.js' -o -name '*.spec.jsx' -o -path '*/__tests__/*' \)

check "builds that skip the tests" "$BUILD" \
  \( -path './.github/workflows/*' -o -path './scripts/*' -o -name 'Dockerfile*' -o -path './backend/pom.xml' \) \
  ! -path './scripts/check-no-disabled-tests.sh'

if [ "$violations" -gt 0 ]; then
  echo "FAILED: $violations violation(s). Fix the test, or justify the line with \"guard-allow: <reason>\"." >&2
  exit 1
fi
echo "OK: no disabled test, $exceptions documented exception(s)."
