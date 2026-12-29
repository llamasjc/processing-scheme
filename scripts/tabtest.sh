#!/bin/bash
# A sketch in tabs (tests/tabs): every tab runs, and errors name the tab and its own line.
cd "$(dirname "$0")/.."
CP="${CP:-$PWD/mode/SchemeMode.jar}"
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1"; echo "  expected: $2"; echo "  got:      $3"; fail=1; fi; }
cp -r tests/tabs/Tabs "$D/"
java -cp "$CP" processing.mode.scheme.SchemeCli "$D/Tabs/Tabs.scm" "$D/out.py" || exit 1
# setup without a window
got=$(sed 's/^run()$/try: setup()\nexcept Exception: pass/' "$D/out.py" > "$D/run.py"; "${PYTHON:-python3}" "$D/run.py" 2>&1 | grep -v ALSA)
check "tabs run together" "6 42" "$(sed -n 1p <<< "$got")"
check "a runtime error names its tab" "Error on line 3 of Zed.scm: car: expected a pair, got ()" "$(sed -n 2p <<< "$got")"
printf '(define (f)\n  (list 1 2)\n' > "$D/Tabs/Ball.scm"
got=$(java -cp "$CP" processing.mode.scheme.SchemeCli "$D/Tabs/Tabs.scm" "$D/out.py" 2>&1 | grep '^[A-Za-z]*\.scm')
check "a syntax error names its tab" "Ball.scm:1" "$(cut -d: -f1,2 <<< "$got")"
exit $fail
