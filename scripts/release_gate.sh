#!/usr/bin/env bash
set -euo pipefail

# Twin Final Release Gate (M8 / V8)
# Usage:
#   ./scripts/release_gate.sh [--artifact path/to/app-release.aab] [--skip-tests] [--with-emulators]

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

ARTIFACT=""
SKIP_TESTS=0
WITH_EMULATORS=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --artifact)
      ARTIFACT="${2:-}"
      shift 2
      ;;
    --skip-tests)
      SKIP_TESTS=1
      shift
      ;;
    --with-emulators)
      WITH_EMULATORS=1
      shift
      ;;
    -h|--help)
      cat <<'EOF'
Usage: ./scripts/release_gate.sh [--artifact path/to/app-release.aab] [--skip-tests] [--with-emulators]

Runs Twin's final release gate checks and prints PASS / FAIL / NOT RUN honestly per gate.
EOF
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 2
      ;;
  esac
done

PASS_COUNT=0
FAIL_COUNT=0
NOT_RUN_COUNT=0

pass() { echo "[PASS]    $1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail() { echo "[FAIL]    $1"; FAIL_COUNT=$((FAIL_COUNT + 1)); }
not_run() { echo "[NOT RUN] $1"; NOT_RUN_COUNT=$((NOT_RUN_COUNT + 1)); }

echo "=== Twin Release Gate (M8 / V8) ==="

# 1. Manifest & Play Policy static checks (permissions, allowBackup, cleartext, app_name <= 30)
if python3 - <<'PY'
import re, sys, xml.etree.ElementTree as ET

manifest = ET.parse('app/src/main/AndroidManifest.xml').getroot()
ns = {'android': 'http://schemas.android.com/apk/res/android'}

perms = [el.attrib.get('{http://schemas.android.com/apk/res/android}name', '') for el in manifest.findall('uses-permission')]
forbidden = [p for p in perms if any(k in p for k in ['CONTACTS', 'LOCATION', 'READ_EXTERNAL_STORAGE', 'READ_MEDIA_', 'CAMERA', 'RECORD_AUDIO'])]
if forbidden:
    print(f"Forbidden permissions declared: {forbidden}")
    sys.exit(1)

app = manifest.find('application')
if app.attrib.get('{http://schemas.android.com/apk/res/android}allowBackup') != 'false':
    print("android:allowBackup must be false")
    sys.exit(1)
if app.attrib.get('{http://schemas.android.com/apk/res/android}networkSecurityConfig') != '@xml/network_security_config':
    print("Missing android:networkSecurityConfig=@xml/network_security_config")
    sys.exit(1)

nsc = ET.parse('app/src/main/res/xml/network_security_config.xml').getroot()
base_cfg = nsc.find('base-config')
if base_cfg is None or base_cfg.attrib.get('cleartextTrafficPermitted') != 'false':
    print("network_security_config.xml must set cleartextTrafficPermitted=false")
    sys.exit(1)

strings = ET.parse('app/src/main/res/values/strings.xml').getroot()
smap = {e.attrib['name']: (e.text or '') for e in strings.findall('string')}
app_name = smap.get('app_name', '')
if not app_name or len(app_name) > 30:
    print(f"Invalid app_name length: '{app_name}'")
    sys.exit(1)
bad_pct = [k for k, v in smap.items() if re.search(r'(?<!%)%(?![%0-9$sdf])', v)]
if bad_pct:
    print(f"Unescaped percent format in strings.xml: {bad_pct}")
    sys.exit(1)

print(f"Manifest permissions OK ({len(perms)}), app_name='{app_name}' ({len(app_name)} chars), strings={len(smap)}")
PY
then
  pass "Static Play policy, manifest, network security, and strings.xml checks"
else
  fail "Static Play policy, manifest, network security, or strings.xml check"
fi

# 2. Required M8 compliance docs exist
MISSING_DOCS=()
for doc in \
  docs/DATA_SAFETY_ANSWERS.md \
  docs/PRIVACY_POLICY.md \
  docs/PLAY_CONSOLE_ANSWERS.md \
  docs/ACCOUNT_DELETION.md \
  docs/LAUNCH_PLAN.md \
  docs/POLICY_AUDIT.md \
  docs/RELEASE_CHECKLIST.md \
  docs/QA_REPORT.md \
  docs/SECURITY.md; do
  [[ -f "$doc" ]] || MISSING_DOCS+=("$doc")
done
if [[ ${#MISSING_DOCS[@]} -eq 0 ]]; then
  pass "All required compliance, security, and launch docs present"
else
  fail "Missing docs: ${MISSING_DOCS[*]}"
fi

# 3. JS syntax checks for rules tests, scripts, and optional Cloud Functions
if command -v node >/dev/null 2>&1; then
  if node --check rules-tests/rules.test.js \
    && node --check scripts/e2e_two_users.js \
    && node --check scripts/review_reports.js \
    && node --check scripts/replay_check.js \
    && node --check functions/test/pushPolicy.test.js; then
    pass "JS syntax checks (rules-tests, scripts, functions)"
  else
    fail "JS syntax checks"
  fi
else
  not_run "JS syntax checks (node not installed)"
fi

# 4. Android JVM & Robolectric unit tests
if [[ "$SKIP_TESTS" -eq 1 ]]; then
  not_run "Unit tests (:app:testDebugUnitTest skipped via --skip-tests)"
else
  if ./gradlew :app:testDebugUnitTest --max-workers=1 --console=plain; then
    pass "Android unit tests (:app:testDebugUnitTest)"
  else
    fail "Android unit tests (:app:testDebugUnitTest)"
  fi
fi

# 5. Firestore rules emulator + two-user E2E
if [[ "$WITH_EMULATORS" -eq 1 ]]; then
  if (cd rules-tests && npm run test:all); then
    pass "Firestore rules emulator + two-user E2E"
  else
    fail "Firestore rules emulator + two-user E2E"
  fi
else
  not_run "Firestore rules emulator & two-user E2E (pass --with-emulators when Java/Firebase emulator is ready)"
fi

# 6. Signed release artifact inspection (scripts/verify_release.sh)
if [[ -n "$ARTIFACT" ]]; then
  if bash scripts/verify_release.sh "$ARTIFACT"; then
    pass "Signed release artifact verification ($ARTIFACT)"
  else
    fail "Signed release artifact verification ($ARTIFACT)"
  fi
elif [[ -f "app/build/outputs/bundle/release/app-release.aab" || -f "app/build/outputs/apk/release/app-release.apk" ]]; then
  if bash scripts/verify_release.sh; then
    pass "Signed release artifact verification (default output)"
  else
    fail "Signed release artifact verification (default output)"
  fi
else
  not_run "Signed release AAB/APK verification (build :app:bundleRelease with production IDs & google-services.json first)"
fi

echo "=== Summary: PASS=$PASS_COUNT FAIL=$FAIL_COUNT NOT_RUN=$NOT_RUN_COUNT ==="
echo "Manual owner gates still required before Play production: live HTTPS Privacy Policy & Account Deletion URLs, 12+ testers x 14 days closed test, docs/QA_REPORT.md device checks, Pre-launch report, and real Firebase/AdMob/Billing/PGS verification."

if [[ "$FAIL_COUNT" -gt 0 ]]; then
  exit 1
fi
