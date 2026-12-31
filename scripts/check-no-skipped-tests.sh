#!/usr/bin/env bash
# Fails if the test reports show a skipped or todo test, or if there is no report to read. Run it after the tests.
#
#   ./scripts/check-no-skipped-tests.sh surefire [directory]   (default: backend/target/surefire-reports)
#   ./scripts/check-no-skipped-tests.sh vitest [file]          (default: frontend/coverage/vitest.json)
#
# Complements check-no-disabled-tests.sh, which reads the sources: this one also sees what is skipped at runtime.
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)

case ${1:-} in
  surefire) report=${2:-"$root/backend/target/surefire-reports"} ;;
  vitest) report=${2:-"$root/frontend/coverage/vitest.json"} ;;
  *)
    echo "Usage: $0 surefire [directory] | vitest [file]" >&2
    exit 2
    ;;
esac

python3 - "$1" "$report" <<'PYTHON'
import json
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path


def fail(message):
    sys.exit(f"FAILED: {message}")


def surefire(directory):
    reports = sorted(directory.glob("TEST-*.xml"))
    if not reports:
        fail(f"no Surefire report (TEST-*.xml) in {directory}")
    total, declared, skipped = 0, 0, []
    for report in reports:
        try:
            suite = ElementTree.parse(report).getroot()
            total += int(suite.attrib["tests"])
            declared += int(suite.attrib["skipped"])
        except (ElementTree.ParseError, KeyError, ValueError) as e:
            fail(f"empty or unreadable report {report}: {e!r}")
        skipped += [f"{case.get('classname')}#{case.get('name')}"
                    for case in suite.iter("testcase") if case.find("skipped") is not None]
    return total, max(declared, len(skipped)), skipped, f"{len(reports)} Surefire report(s)"


def vitest(file):
    try:
        report = json.loads(file.read_text(encoding="utf-8"))
        total = int(report["numTotalTests"])
        declared = int(report["numPendingTests"]) + int(report["numTodoTests"])
        tests = [(test["status"], f"{suite['name']} > {test['fullName']}")
                 for suite in report["testResults"] for test in suite["assertionResults"]]
    except FileNotFoundError:
        fail(f"no Vitest report at {file}")
    except (ValueError, KeyError, TypeError) as e:
        fail(f"empty or unreadable report {file}: {e!r}")
    if len(tests) != total:
        fail(f"{file} announces {total} test(s) but lists {len(tests)}")
    skipped = [f"{name} ({status})" for status, name in tests
               if status in ("skipped", "pending", "todo", "disabled")]
    return total, max(declared, len(skipped)), skipped, "the Vitest report"


kind, path = sys.argv[1], Path(sys.argv[2])
total, count, skipped, source = {"surefire": surefire, "vitest": vitest}[kind](path)
if total == 0:
    fail(f"no test in {source}: {path}")
if count > 0:
    for name in skipped:
        print(f"  {name}", file=sys.stderr)
    fail(f"{count} skipped or todo test(s) out of {total} in {source}")
print(f"OK: {total} test(s), 0 skipped, in {source}")
PYTHON
