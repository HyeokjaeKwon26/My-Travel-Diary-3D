"""Check local test evidence, signed APKs and the exact files for GitHub Releases.

Run from each checkout after testDebugUnitTest and lintDebug. Put both signed APKs
and RELEASE_NOTES.txt in artifacts/<version>/, then run with Python 3.11+:
  python tools/release_gate.py prepare --previous-code 99 --sdk <android-sdk>
  python tools/release_gate.py verify --previous-code 99 --sdk <android-sdk> --ci

Use --assets with verify to check files downloaded from a draft before publishing.
No command changes a GitHub release or uploads signing material.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

from prepare_app_update import CERTIFICATES, prepare

ROOT = Path(__file__).resolve().parents[1]


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def reports(build):
    total = 0
    for path in (build / "test-results/testDebugUnitTest").glob("TEST-*.xml"):
        suite = ET.parse(path).getroot()
        count = int(suite.attrib["tests"])
        require(suite.tag == "testsuite" and len(suite.findall("testcase")) == count,
                f"Incomplete test results: {path.name}")
        require(all(int(suite.attrib[key]) == 0 for key in ("skipped", "failures", "errors")),
                f"Skipped or failed tests: {path.name}")
        total += count
    require(total > 0, "Run testDebugUnitTest first")
    lint = ET.parse(build / "reports/lint-results-debug.xml").getroot()
    require(lint.tag == "issues", "Incomplete lint report")
    for issue in lint.findall("issue"):
        require(issue.attrib["severity"] not in ("Fatal", "Error"), f"Lint failed: {issue.attrib['id']}")
    print(f"{total} local unit tests passed; no lint errors")


def passed_ci(runs, sha):
    require(len(runs) == 1 and runs[0]["headSha"] == sha and runs[0]["status"] == "completed"
            and runs[0]["conclusion"] == "success", f"No successful Android validation for {sha}")


def ci(repo):
    def output(*args):
        return subprocess.check_output(args, cwd=ROOT, text=True, encoding="utf-8").strip()

    sha = output("git", "rev-parse", "HEAD")
    require(not output("git", "status", "--porcelain", "--untracked-files=no"),
            "Commit tracked changes before approving a release")
    require(not output("git", "ls-files", "--others", "--exclude-standard", "--", "app/src", "journey-engine/src"),
            "Commit untracked application sources before approving a release")
    name = f"HyeokjaeKwon26/{repo}"
    require(output("gh", "api", f"repos/{name}/commits/main", "--jq", ".sha") == sha,
            "Candidate is not the current main commit")
    runs = json.loads(output("gh", "run", "list", "-R", name, "--workflow", "android.yml",
                             "--branch", "main", "--event", "push", "--commit", sha, "--limit", "1",
                             "--json", "headSha,status,conclusion"))
    passed_ci(runs, sha)
    print(f"Android validation passed for main {sha}")


def check_manifest(actual, signed, app_id, version, code, minimum, previous):
    require(signed["applicationId"] == app_id and signed["versionName"] == version
            and signed["versionCode"] == code and signed["minSdk"] == minimum,
            "Signed package/version/minSdk differs from this checkout")
    require(0 < previous < code, "versionCode must increase over the installed release")
    require(signed["variants"]["arm64-v8a"]["apkBytes"] < signed["apkBytes"],
            "Updater would ignore the ARM64 variant")
    require(len(actual) <= 65536, "Manifest exceeds updater read limit")
    # Serializing with sorted keys distinguishes booleans, integers and floats.
    require(json.dumps(json.loads(actual), sort_keys=True) == json.dumps(signed, sort_keys=True),
            "update-next.json differs from signed APKs or notes")


def checksum_lines(signed, notes, manifest):
    lines = []
    for apk in (signed["variants"]["arm64-v8a"], signed):
        lines.append(f"{apk['sha256']}  {apk['apkUrl'].split('/')[-1]}")
    for name, data in (("update-next.json", manifest), ("RELEASE_NOTES.txt", notes)):
        lines.append(f"{hashlib.sha256(data).hexdigest()}  {name}")
    return lines


def current_summary(version):
    values = ET.parse(ROOT / "app/src/main/res/values/release_notes.xml").getroot()
    require(values.findtext("string[@name='release_summary_version']") == version,
            "Update the App Info summary for this version")
    summary = (values.findtext("string[@name='release_summary']") or "").strip()
    require(summary, "Empty App Info summary")
    return summary


def release(args):
    config = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

    def setting(key):
        values = re.findall(rf'^\s*{key}\s*=\s*"?([.\w]+)"?\s*$', config, re.M)
        require(len(values) == 1, f"Expected one {key} in app/build.gradle.kts")
        return values[0]

    app_id, version = setting("applicationId"), setting("versionName")
    repo = CERTIFICATES[app_id][0]
    edition = "3D" if repo.endswith("-3D") else "2D"
    require(re.fullmatch(r"\d+\.\d+\.\d+", version), "Expected a stable release version")
    if args.ci:
        ci(repo)
    assets = args.assets or ROOT / "artifacts" / version
    prefix = f"My-Travel-Diary-{edition}-{version}"
    universal = assets / f"{prefix}-universal.apk"
    arm64 = assets / f"{prefix}-arm64-v8a.apk"
    notes = assets / "RELEASE_NOTES.txt"
    text = notes.read_text(encoding="utf-8")
    require(current_summary(version) in text, "App Info summary differs from release notes")
    manifest = assets / "update-next.json"
    checksums = assets / "SHA256SUMS.txt"
    # Always reconstruct from the bytes in the distribution directory. Never
    # overwrite a stale manifest during verification or before both APKs pass.
    with tempfile.TemporaryDirectory(dir=assets) as temp:
        staged = Path(temp) / manifest.name
        prepare(universal, f"v{version}", text, args.sdk, staged, arm64)
        for apk in (universal, arm64):
            subprocess.run([sys.executable, "-E", str(ROOT / "tools/verify_release_jni.py"), str(apk)], check=True)
        signed = json.loads(staged.read_bytes())
        candidate = staged if args.action == "prepare" else manifest
        data = candidate.read_bytes()
        check_manifest(data, signed, app_id, version, int(setting("versionCode")), int(setting("minSdk")),
                       args.previous_code)
        lines = checksum_lines(signed, notes.read_bytes(), data)
        if args.action == "prepare":
            sums = Path(temp) / checksums.name
            sums.write_text("\n".join(lines) + "\n", encoding="ascii")
            sums.replace(checksums)
            staged.replace(manifest)
        require(sorted(checksums.read_text(encoding="ascii").splitlines()) == sorted(lines),
                "SHA256SUMS.txt differs from the four release assets")
    print(f"Verified {edition} {version} signed APKs, manifest and checksums in {assets}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("action", choices=("reports", "prepare", "verify"))
    parser.add_argument("--previous-code", type=int)
    parser.add_argument("--sdk", type=Path, default=Path(os.environ.get("ANDROID_HOME", os.environ.get("ANDROID_SDK_ROOT", "."))))
    parser.add_argument("--assets", type=Path)
    parser.add_argument("--ci", action="store_true", help="Require a green GitHub Actions run on this main commit")
    args = parser.parse_args()
    if args.action != "verify" and (args.assets or args.ci):
        parser.error("--assets and --ci require verify")
    reports(ROOT / "app/build")
    if args.action != "reports":
        if args.previous_code is None:
            parser.error("Supply --previous-code from the currently published update-next.json")
        release(args)


if __name__ == "__main__":
    main()
