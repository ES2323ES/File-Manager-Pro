#!/usr/bin/env python3
"""
כלי מרכזי לאימות וייצור נתוני יומן השינויים מתוך CHANGELOG.md:
- --validate : בודק תקינות סכמה, גירסאות וסעיפים ב-CHANGELOG.md (מונע גירסה חסרה/שבורה ב-CI)
- --generate-assets : מייצר את app/src/main/assets/changelog.json לשימוש יומן השינויים באפליקציה
- --release-notes <version> : מדפיס הערות שחרור נקיות ל-GitHub Release לגירסה המבוקשת (ללא שורות מיותרות)
- --latest-version : מדפיס את מספר הגירסה האחרונה ב-CHANGELOG.md (ללא קידומת v)
"""

import argparse
import json
import re
import sys
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
CHANGELOG_PATH = ROOT_DIR / "CHANGELOG.md"
ASSET_JSON_PATH = ROOT_DIR / "app" / "src" / "main" / "assets" / "changelog.json"


def parse_changelog(md_text: str):
    versions = []
    current = None
    section = None

    for raw_line in md_text.splitlines():
        line = raw_line.rstrip()
        stripped = line.strip()

        m_ver = re.match(r"^##\s+v?([0-9]+(?:\.[0-9]+)+)\s*$", stripped)
        if m_ver:
            if current is not None:
                finalize_entry(current)
                versions.append(current)
            current = {
                "version": m_ver.group(1),
                "short_summary": "",
                "overview": "",
                "features": [],
                "fixes": [],
            }
            section = None
            continue

        if current is None:
            continue

        if stripped == "---":
            section = None
            continue

        if stripped.startswith("### "):
            heading = stripped[4:].strip()
            if heading == "תיאור מקוצר":
                section = "short"
            elif heading == "תיאור כללי":
                section = "overview"
            elif heading == "תכונות חדשות":
                section = "features"
            elif heading == "תיקוני באגים":
                section = "fixes"
            else:
                section = None
            continue

        if not stripped:
            continue

        if section == "short":
            current["short_summary"] = (
                (current["short_summary"] + " " + stripped).strip()
                if current["short_summary"]
                else stripped
            )
        elif section == "overview":
            current["overview"] = (
                (current["overview"] + " " + stripped).strip()
                if current["overview"]
                else stripped
            )
        elif section == "features":
            if stripped.startswith("- "):
                current["features"].append(stripped[2:].strip())
            elif current["features"]:
                current["features"][-1] = (current["features"][-1] + " " + stripped).strip()
        elif section == "fixes":
            if stripped.startswith("- "):
                current["fixes"].append(stripped[2:].strip())
            elif current["fixes"]:
                current["fixes"][-1] = (current["fixes"][-1] + " " + stripped).strip()

    if current is not None:
        finalize_entry(current)
        versions.append(current)

    return versions


def finalize_entry(entry: dict):
    entry["short_summary"] = entry["short_summary"].strip()
    entry["overview"] = entry["overview"].strip()


def validate_versions(versions, build_gradle_path: Path = None):
    if not versions:
        raise ValueError("CHANGELOG.md does not contain any version sections")
    seen = set()
    for v in versions:
        ver = v["version"]
        if ver in seen:
            raise ValueError(f"Duplicate version in CHANGELOG.md: {ver}")
        seen.add(ver)
        if not v["short_summary"]:
            raise ValueError(f"Version {ver} is missing 'תיאור מקוצר'")
        if not v["overview"]:
            raise ValueError(f"Version {ver} is missing 'תיאור כללי'")
        if not v["features"] and not v["fixes"]:
            raise ValueError(f"Version {ver} must have at least one item in 'תכונות חדשות' or 'תיקוני באגים'")

    if build_gradle_path and build_gradle_path.exists():
        gradle_text = build_gradle_path.read_text(encoding="utf-8")
        m = re.search(r'versionName\s+"([^"]+)"', gradle_text)
        if m:
            gradle_ver = m.group(1).strip()
            latest_ver = versions[0]["version"]
            if gradle_ver != latest_ver:
                raise ValueError(
                    f"Latest CHANGELOG.md version ({latest_ver}) does not match app/build.gradle versionName ({gradle_ver})"
                )


def format_release_notes(entry: dict) -> str:
    lines = [f"## גירסה v{entry['version']}", ""]
    if entry["overview"]:
        lines.append(entry["overview"])
        lines.append("")
    if entry["features"]:
        lines.append("### תכונות חדשות")
        for item in entry["features"]:
            lines.append(f"- {item}")
        lines.append("")
    if entry["fixes"]:
        lines.append("### תיקוני באגים")
        for item in entry["fixes"]:
            lines.append(f"- {item}")
        lines.append("")
    return "\n".join(lines).strip() + "\n"


def generate_assets_json(versions):
    ASSET_JSON_PATH.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "latestVersion": versions[0]["version"] if versions else "",
        "versions": versions,
    }
    ASSET_JSON_PATH.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )


def main():
    parser = argparse.ArgumentParser(description="CHANGELOG.md validator and generator")
    parser.add_argument("--validate", action="store_true", help="Validate CHANGELOG.md and sync with build.gradle")
    parser.add_argument("--generate-assets", action="store_true", help="Generate app/src/main/assets/changelog.json")
    parser.add_argument("--release-notes", metavar="VERSION", help="Print Markdown release notes for VERSION")
    parser.add_argument("--latest-version", action="store_true", help="Print latest version string from CHANGELOG.md")
    args = parser.parse_args()

    if not CHANGELOG_PATH.exists():
        print(f"ERROR: Missing {CHANGELOG_PATH}", file=sys.stderr)
        sys.exit(1)

    versions = parse_changelog(CHANGELOG_PATH.read_text(encoding="utf-8"))

    if args.validate:
        validate_versions(versions, ROOT_DIR / "app" / "build.gradle")
        print(f"CHANGELOG.md valid: {len(versions)} versions (latest v{versions[0]['version']})")

    if args.generate_assets:
        validate_versions(versions, None)
        generate_assets_json(versions)
        print(f"Generated {ASSET_JSON_PATH} ({len(versions)} versions)")

    if args.latest_version:
        if not versions:
            sys.exit(1)
        print(versions[0]["version"])

    if args.release_notes:
        req = args.release_notes.lstrip("vV").strip()
        match = next((v for v in versions if v["version"] == req), None)
        if match is None:
            print(f"ERROR: Version {req} not found in CHANGELOG.md", file=sys.stderr)
            sys.exit(1)
        sys.stdout.write(format_release_notes(match))


if __name__ == "__main__":
    main()
