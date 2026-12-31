#!/usr/bin/env bash
# Fails if a test is disabled or focused, or if a build skips the tests.
#
#   ./scripts/check-no-disabled-tests.sh [directory]     (default: this repository)
#
# Escape hatch, to be justified in review: a line that contains "guard-allow: <reason>" is accepted, only in the files
# of ALLOWED_FILES and with a reason of at least MIN_REASON characters, for example
#   RUN mvn -B package -DskipTests # guard-allow: the full test suites run in CI
# Anywhere else, the marker itself is a violation. Only the documentation (*.md) and this script may mention it.
set -euo pipefail

cd "${1:-"$(dirname "${BASH_SOURCE[0]}")/.."}"

readonly ALLOWED_FILES=('./backend/Dockerfile')
readonly MIN_REASON=15
# "Disabled" also matches @DisabledIf*, @DisabledOn*, etc.
readonly JAVA='@([[:alnum:]_.]+\.)?(Disabled|Enabled(If|On|ForJreRange|InNativeImage)|Ignore([^[:alnum:]_]|$))|assumeTrue\([[:space:]]*false|assumeFalse\([[:space:]]*true'
# The first group keeps words such as "benefit(" and methods such as "model.fit(" out.
readonly FRONTEND='(^|[^[:alnum:]_.$])((it|describe|test|suite)(\.[[:alnum:]]+)*\.(skip|only|todo|skipIf|runIf)([^[:alnum:]_]|$)|(xit|xdescribe|xtest|fit|fdescribe)[[:space:]]*\()'
readonly BUILD='-DskipTests|-Dmaven\.test\.skip|<skipTests>|<maven\.test\.skip>'

violations=0
exceptions=0

# Prints the files that match the given find expression, separated by NUL.
files() {
  find . \( -name .git -o -name node_modules -o -name target -o -name .next -o -name dist -o -name build \) -prune \
    -o -type f \( "$@" \) -print0
}

is_allowed_file() {
  local allowed
  for allowed in "${ALLOWED_FILES[@]}"; do
    [ "$1" != "$allowed" ] || return 0
  done
  return 1
}

# has_reason <line>: whether the marker is followed by a long enough reason.
has_reason() {
  local reason
  case $1 in *guard-allow:*) ;; *) return 1 ;; esac
  reason=${1#*guard-allow:}
  reason=${reason#"${reason%%[![:space:]]*}"}
  reason=${reason%"${reason##*[![:space:]]}"}
  [ "${#reason}" -ge "$MIN_REASON" ]
}

# check <label> <forbidden pattern> <find expression...>
check() {
  local label=$1 pattern=$2 list allowed='' refused='' count line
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
    [ -n "$found" ] || continue
    while IFS= read -r line; do
      if is_allowed_file "$file" && has_reason "$line"; then
        allowed+="${allowed:+$'\n'}$line"
      else
        refused+="${refused:+$'\n'}$line"
      fi
    done <<< "$found"
  done < "$list"
  rm -f "$list"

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

# Every marker of the repository must be in an allowed file, with a reason, even on a line that nothing forbids.
check_markers() {
  local list file found line problem
  list=$(mktemp)
  files ! -name '*.md' ! -path './scripts/check-no-disabled-tests.sh' > "$list"
  while IFS= read -r -d '' file; do
    local status=0
    found=$(grep -InHF -e 'guard-allow' -- "$file") || status=$?
    [ "$status" -le 1 ] || { rm -f "$list"; exit "$status"; }
    [ -n "$found" ] || continue
    while IFS= read -r line; do
      if ! is_allowed_file "$file"; then
        problem="guard-allow is not accepted in this file (allowed: ${ALLOWED_FILES[*]#./})"
      elif ! has_reason "$line"; then
        problem="guard-allow needs \": <reason>\" with at least $MIN_REASON characters"
      else
        continue
      fi
      echo "FORBIDDEN ($problem):" >&2
      echo "  ${line#./}" >&2
      violations=$((violations + 1))
    done <<< "$found"
  done < "$list"
  rm -f "$list"
  echo "Checked the guard-allow markers"
}

check "disabled Java tests" "$JAVA" \
  -path './backend/src/test/*' -name '*.java'

check "skipped or focused frontend tests" "$FRONTEND" \
  -path './frontend/*' \( -name '*.test.ts' -o -name '*.test.tsx' -o -name '*.test.js' -o -name '*.test.jsx' \
  -o -name '*.spec.ts' -o -name '*.spec.tsx' -o -name '*.spec.js' -o -name '*.spec.jsx' -o -path '*/__tests__/*' \)

check "builds that skip the tests" "$BUILD" \
  \( -path './.github/workflows/*' -o -path './scripts/*' -o -name 'Dockerfile*' -o -path './backend/pom.xml' \) \
  ! -path './scripts/check-no-disabled-tests.sh'

check_markers

if [ "$violations" -gt 0 ]; then
  echo "FAILED: $violations violation(s). Fix the test or the build. Exceptions are limited to: ${ALLOWED_FILES[*]#./}." >&2
  exit 1
fi
echo "OK: no disabled test, $exceptions documented exception(s)."
