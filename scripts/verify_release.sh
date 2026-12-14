#!/usr/bin/env bash
set -euo pipefail

# Verifies a built Twin release AAB or APK before Play Console upload.
# Usage:
#   ./scripts/verify_release.sh [path/to/app-release.aab|app-release.apk]

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET="${1:-}"

if [[ "$TARGET" == "-h" || "$TARGET" == "--help" ]]; then
  cat <<'EOF'
Usage: ./scripts/verify_release.sh [artifact_path]

Inspects a release .aab or .apk (or defaults to app/build/outputs/bundle/release/app-release.aab
or app/build/outputs/apk/release/app-release.apk) and fails if:
  1. android:debuggable is true
  2. androidx.compose.ui.tooling.PreviewActivity is present in the manifest
  3. Sample or zero-placeholder AdMob IDs (3940256099942544 or 0000000000000000) are present
  4. applicationId contains 'aistudio', 'example', or 'REPLACE_'
  5. google_app_id resource is missing (or placeholder Play Games IDs remain)
  6. android:allowBackup is true
EOF
  exit 0
fi

if [[ -z "$TARGET" ]]; then
  CANDIDATES=(
    "$ROOT_DIR/app/build/outputs/bundle/release/app-release.aab"
    "$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"
    "$ROOT_DIR/app/build/intermediates/intermediary_bundle/release/packageReleaseBundle/intermediary-bundle.aab"
  )
  for c in "${CANDIDATES[@]}"; do
    if [[ -f "$c" ]]; then
      TARGET="$c"
      break
    fi
  done
fi

if [[ -z "$TARGET" || ! -f "$TARGET" ]]; then
  echo "ERROR: No release AAB or APK found. Pass an artifact path or build :app:bundleRelease / :app:assembleRelease first." >&2
  exit 2
fi

AAPT2_BIN="$(command -v aapt2 || true)"
if [[ -z "$AAPT2_BIN" && -n "${ANDROID_SDK_ROOT:-}" && -d "${ANDROID_SDK_ROOT}/build-tools" ]]; then
  AAPT2_BIN="$(find "${ANDROID_SDK_ROOT}/build-tools" -name aapt2 -type f 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [[ -z "$AAPT2_BIN" ]]; then
  AAPT2_BIN="$(find /opt/gradle /root/.gradle "$HOME/.gradle" -name aapt2 -type f 2>/dev/null | head -n 1 || true)"
fi

echo "Verifying artifact: $TARGET"
if [[ -n "$AAPT2_BIN" ]]; then
  echo "Using aapt2: $AAPT2_BIN"
fi

python3 - "$TARGET" "$AAPT2_BIN" <<'PY'
import os
import re
import subprocess
import sys
import zipfile

artifact = sys.argv[1]
aapt2 = sys.argv[2]

failures = []


def read_varint(buf, pos):
    result = 0
    shift = 0
    while pos < len(buf):
        b = buf[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if not (b & 0x80):
            return result, pos
        shift += 7
    raise ValueError("Truncated varint")


def parse_pb_fields(buf):
    pos = 0
    fields = []
    while pos < len(buf):
        tag, pos = read_varint(buf, pos)
        field_num = tag >> 3
        wire_type = tag & 0x7
        if wire_type == 0:
            val, pos = read_varint(buf, pos)
            fields.append((field_num, wire_type, val))
        elif wire_type == 1:
            val = buf[pos : pos + 8]
            pos += 8
            fields.append((field_num, wire_type, val))
        elif wire_type == 2:
            length, pos = read_varint(buf, pos)
            val = buf[pos : pos + length]
            pos += length
            fields.append((field_num, wire_type, val))
        elif wire_type == 5:
            val = buf[pos : pos + 4]
            pos += 4
            fields.append((field_num, wire_type, val))
        else:
            break
    return fields


def decode_pb_xml_elements(node_bytes, out_attrs):
    # aapt.pb.XmlNode: 1 = element (XmlElement), 2 = text
    for fnum, wtype, val in parse_pb_fields(node_bytes):
        if fnum == 1 and wtype == 2:
            elem_name = ""
            attrs = {}
            children = []
            # aapt.pb.XmlElement: 1 = namespace_declaration, 3 = name, 4 = attribute, 5 = child
            for efnum, ewtype, eval_bytes in parse_pb_fields(val):
                if efnum == 3 and ewtype == 2:
                    elem_name = eval_bytes.decode("utf-8", errors="replace")
                elif efnum == 4 and ewtype == 2:
                    # aapt.pb.XmlAttribute: 1 = namespace_uri, 2 = name, 3 = value, 5 = compiled_item
                    attr_name = ""
                    attr_val = ""
                    bool_val = None
                    for afnum, awtype, aval in parse_pb_fields(eval_bytes):
                        if afnum == 2 and awtype == 2:
                            attr_name = aval.decode("utf-8", errors="replace")
                        elif afnum == 3 and awtype == 2:
                            attr_val = aval.decode("utf-8", errors="replace")
                        elif afnum == 5 and awtype == 2:
                            for ifnum, iwtype, ival in parse_pb_fields(aval):
                                if ifnum == 2 and iwtype == 2:
                                    for pfnum, pwtype, pval in parse_pb_fields(ival):
                                        if pwtype == 0 and pfnum in (9, 10, 18):
                                            bool_val = bool(pval)
                    if bool_val is not None and not attr_val:
                        attr_val = "true" if bool_val else "false"
                    attrs[attr_name] = attr_val
                elif efnum == 5 and ewtype == 2:
                    children.append(eval_bytes)
            out_attrs.append((elem_name, attrs))
            for ch in children:
                decode_pb_xml_elements(ch, out_attrs)


def extract_pb_strings(data):
    found = set()
    for m in re.finditer(rb"[A-Za-z0-9_.:/~\-]{4,}", data):
        found.add(m.group(0).decode("ascii", errors="ignore"))
    return found


ext = os.path.splitext(artifact)[1].lower()
with zipfile.ZipFile(artifact, "r") as zf:
    names = zf.namelist()

    if ext == ".aab" or "base/manifest/AndroidManifest.xml" in names:
        if "base/manifest/AndroidManifest.xml" not in names:
            failures.append("AAB missing base/manifest/AndroidManifest.xml")
            manifest_elements = []
            manifest_blob = b""
        else:
            manifest_blob = zf.read("base/manifest/AndroidManifest.xml")
            manifest_elements = []
            decode_pb_xml_elements(manifest_blob, manifest_elements)

        pkg = ""
        debuggable = False
        allow_backup = False
        preview_activities = []
        admob_app_ids = []

        for elem, attrs in manifest_elements:
            if elem == "manifest":
                pkg = attrs.get("package", "")
            elif elem == "application":
                if attrs.get("debuggable", "").lower() == "true":
                    debuggable = True
                if attrs.get("allowBackup", "").lower() == "true":
                    allow_backup = True
            elif elem == "activity":
                act_name = attrs.get("name", "")
                if "PreviewActivity" in act_name or "androidx.compose.ui.tooling" in act_name:
                    preview_activities.append(act_name)
            elif elem == "meta-data":
                if attrs.get("name") == "com.google.android.gms.ads.APPLICATION_ID":
                    admob_app_ids.append(attrs.get("value", ""))

        res_strings = extract_pb_strings(zf.read("base/resources.pb")) if "base/resources.pb" in names else set()
        dex_blobs = b"".join(zf.read(n) for n in names if n.startswith("base/dex/") and n.endswith(".dex"))
        dex_strings = extract_pb_strings(dex_blobs)
        manifest_strings = extract_pb_strings(manifest_blob)
        all_strings = res_strings | dex_strings | manifest_strings

        has_google_app_id = "google_app_id" in res_strings
    else:
        manifest_txt = ""
        badging_txt = ""
        resources_txt = ""
        if aapt2:
            badging = subprocess.run([aapt2, "dump", "badging", artifact], capture_output=True, text=True)
            badging_txt = badging.stdout
            xmltree = subprocess.run(
                [aapt2, "dump", "xmltree", artifact, "--file", "AndroidManifest.xml"],
                capture_output=True,
                text=True,
            )
            manifest_txt = xmltree.stdout
            res = subprocess.run([aapt2, "dump", "resources", artifact], capture_output=True, text=True)
            resources_txt = res.stdout

        pkg_match = re.search(r"package:\s+name='([^']+)'", badging_txt)
        if not pkg_match:
            pkg_match = re.search(r'package="([^"]+)"', manifest_txt)
        pkg = pkg_match.group(1) if pkg_match else ""

        debuggable = ("application-debuggable" in badging_txt) or (
            "android:debuggable" in manifest_txt and "=true" in manifest_txt
        )
        allow_backup = ("android:allowBackup" in manifest_txt and "true" in manifest_txt.split("allowBackup")[1][:40])
        preview_activities = (
            ["androidx.compose.ui.tooling.PreviewActivity"]
            if ("PreviewActivity" in manifest_txt or "androidx.compose.ui.tooling" in manifest_txt)
            else []
        )

        admob_app_ids = re.findall(r"ca-app-pub-[0-9~/-]+", manifest_txt)
        dex_blobs = b"".join(zf.read(n) for n in names if re.match(r"classes\d*\.dex$", n))
        res_blob = zf.read("resources.arsc") if "resources.arsc" in names else b""
        dex_strings = extract_pb_strings(dex_blobs)
        res_strings = extract_pb_strings(res_blob)
        all_strings = dex_strings | res_strings | set(manifest_txt.split()) | set(resources_txt.split())
        has_google_app_id = ("google_app_id" in resources_txt) or ("google_app_id" in res_strings)

    if debuggable:
        failures.append("Build is debuggable (android:debuggable=true).")
    if allow_backup:
        failures.append("android:allowBackup is true (must be false for release hygiene).")
    if preview_activities:
        failures.append(f"Compose UI tooling PreviewActivity present in manifest: {', '.join(preview_activities)}")

    if not pkg:
        failures.append("Could not determine applicationId/package name from manifest.")
    elif "aistudio" in pkg.lower() or "example" in pkg.lower() or "replace_" in pkg.lower():
        failures.append(f"Placeholder applicationId detected: {pkg}")

    # Check manifest APPLICATION_ID for test/zero placeholders, and dex/resources for Google sample ad unit IDs (3940256099942544)
    # Note: Google UMP SDK embeds 'ca-app-pub-0000000000000000~0000000000' in an error doc-string inside classes.dex, so check 0000000000000000 on manifest/resources only.
    bad_manifest_admob = [
        v for v in admob_app_ids if "3940256099942544" in v or "0000000000000000" in v or "~0000000000" in v
    ]
    bad_sample_units = sorted(
        set(re.findall(r"ca-app-pub-3940256099942544[~/][A-Za-z0-9_-]+", "\n".join(all_strings)))
    )
    bad_res_zeros = sorted(
        set(re.findall(r"ca-app-pub-0000000000000000[~/][A-Za-z0-9_-]+", "\n".join(res_strings)))
    )
    all_bad_admob = sorted(set(bad_manifest_admob + bad_sample_units + bad_res_zeros))
    if all_bad_admob:
        failures.append(f"Test or zero-placeholder AdMob ID(s) found: {', '.join(all_bad_admob)}")

    if not has_google_app_id:
        failures.append("Missing Firebase 'google_app_id' resource (built without app/google-services.json).")

    if "REPLACE_WITH_LEADERBOARD_ID" in "\n".join(all_strings):
        failures.append("Placeholder Play Games leaderboard ID ('REPLACE_WITH_LEADERBOARD_ID') present.")

print(f"Package: {pkg or '<unknown>'}")
print(f"Debuggable: {debuggable}")
print(f"AllowBackup: {allow_backup}")
print(f"PreviewActivity count: {len(preview_activities)}")
print(f"AdMob manifest IDs: {', '.join(admob_app_ids) if admob_app_ids else '<none>'}")
print(f"Has google_app_id: {has_google_app_id}")

if failures:
    print("\nVERIFICATION FAILED:")
    for f in failures:
        print(f"  - {f}")
    sys.exit(1)

print("\nVERIFICATION PASSED: artifact is clean for Google Play release.")
PY
