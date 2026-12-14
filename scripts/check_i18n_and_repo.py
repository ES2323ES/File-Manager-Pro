#!/usr/bin/env python3
"""
Repository, i18n, and AGENTS.md compliance guard script:
1. Fails if deprecated fork slug appears anywhere in source/resources/CI/docs.
2. Fails if emoji characters appear anywhere in Java, XML, CHANGELOG.md, CI workflows, or scripts.
3. Fails if Java code references R.string.<key> that does not exist in values/strings.xml.
4. Audits hardcoded Hebrew literals in Java source files (fails only with --strict-hebrew).
"""

import argparse
import re
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT_DIR = Path(__file__).resolve().parent.parent
STRINGS_XML = ROOT_DIR / "app" / "src" / "main" / "res" / "values" / "strings.xml"
FORBIDDEN_FORK_SLUG = ("ys" + "mauas/file-manager-pro").lower()

EMOJI_RE = re.compile(
    "["
    "\U0001F300-\U0001F5FF"
    "\U0001F600-\U0001F64F"
    "\U0001F680-\U0001F6FF"
    "\U0001F700-\U0001F77F"
    "\U0001F780-\U0001F7FF"
    "\U0001F800-\U0001F8FF"
    "\U0001F900-\U0001F9FF"
    "\U0001FA00-\U0001FA6F"
    "\U0001FA70-\U0001FAFF"
    "\u2600-\u26FF"
    "\u2700-\u27BF"
    "]",
    flags=re.UNICODE,
)

R_STRING_RE = re.compile(r"\bR\.string\.([a-zA-Z0-9_]+)\b")
JAVA_STRING_RE = re.compile(r'"((?:[^"\\]|\\.)*)"')
HEBREW_CHAR_RE = re.compile(r"[\u0590-\u05FF]")


def load_defined_strings() -> set:
    if not STRINGS_XML.exists():
        raise FileNotFoundError(f"Missing {STRINGS_XML}")
    tree = ET.parse(STRINGS_XML)
    root = tree.getroot()
    names = set()
    for elem in root.findall("string"):
        name = elem.attrib.get("name")
        if name:
            names.add(name)
    return names


def iter_checked_files():
    targets = [
        ROOT_DIR / "app" / "src",
        ROOT_DIR / ".github",
        ROOT_DIR / "scripts",
    ]
    for root in targets:
        if not root.exists():
            continue
        for path in root.rglob("*"):
            if path.is_file() and path.suffix in {".java", ".xml", ".yml", ".yaml", ".py"}:
                yield path
    for doc in ["CHANGELOG.md", "AGENTS.md", "README.md", "CONTRIBUTING.md"]:
        p = ROOT_DIR / doc
        if p.exists():
            yield p
    docs_dir = ROOT_DIR / "docs"
    if docs_dir.exists():
        for path in docs_dir.rglob("*.md"):
            if path.is_file():
                yield path


OWNER_PRIVACY_FORBIDDEN = ("es" + "2323es").lower()
PRIVACY_SENSITIVE_FILES = [
    ROOT_DIR / "app" / "src" / "main" / "res" / "values" / "strings.xml",
    ROOT_DIR / "app" / "src" / "kosher" / "res" / "values" / "strings.xml",
    ROOT_DIR / "app" / "src" / "main" / "assets" / "LICENSE",
    ROOT_DIR / "CHANGELOG.md",
    ROOT_DIR / "app" / "src" / "main" / "assets" / "changelog.json",
    ROOT_DIR / "app" / "src" / "main" / "java" / "com" / "aishhatorah" / "filemanagerpro" / "AboutDialogHelper.java",
    ROOT_DIR / "app" / "src" / "main" / "java" / "com" / "aishhatorah" / "filemanagerpro" / "DiagnosticsActivity.java",
    ROOT_DIR / "app" / "src" / "main" / "java" / "com" / "aishhatorah" / "filemanagerpro" / "FirstLaunchOnboardingActivity.java",
    ROOT_DIR / "app" / "src" / "main" / "java" / "com" / "aishhatorah" / "filemanagerpro" / "UpdateChecker.java",
]


def check_repo_and_emojis():
    errors = []
    for path in iter_checked_files():
        text = path.read_text(encoding="utf-8", errors="replace")
        rel = path.relative_to(ROOT_DIR)
        for line_no, line in enumerate(text.splitlines(), start=1):
            if FORBIDDEN_FORK_SLUG in line.lower():
                errors.append(f"Forbidden fork repo slug reference in {rel}:{line_no}")
            m_emoji = EMOJI_RE.search(line)
            if m_emoji:
                errors.append(
                    f"Emoji character U+{ord(m_emoji.group(0)[0]):04X} not allowed by AGENTS.md in {rel}:{line_no}"
                )
    for sensitive in PRIVACY_SENSITIVE_FILES:
        if not sensitive.exists():
            continue
        text = sensitive.read_text(encoding="utf-8", errors="replace")
        rel = sensitive.relative_to(ROOT_DIR)
        for line_no, line in enumerate(text.splitlines(), start=1):
            if OWNER_PRIVACY_FORBIDDEN in line.lower():
                errors.append(f"Privacy violation: GitHub owner handle exposed in {rel}:{line_no}")
    return errors


def iter_app_java_files():
    for src_set in ("main", "regular", "kosher"):
        java_dir = ROOT_DIR / "app" / "src" / src_set / "java"
        if java_dir.exists():
            yield from java_dir.rglob("*.java")


def check_missing_r_strings(defined_strings: set):
    errors = []
    for path in iter_app_java_files():
        text = path.read_text(encoding="utf-8", errors="replace")
        rel = path.relative_to(ROOT_DIR)
        for line_no, line in enumerate(text.splitlines(), start=1):
            for m in R_STRING_RE.finditer(line):
                key = m.group(1)
                if key not in defined_strings:
                    errors.append(f"Missing R.string.{key} in strings.xml (referenced at {rel}:{line_no})")
    return errors


def strip_java_comments_keep_strings(text: str) -> str:
    out = []
    i = 0
    n = len(text)
    in_str = False
    in_char = False
    in_line_comment = False
    in_block_comment = False
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
                out.append(ch)
            i += 1
            continue
        if in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                i += 2
            else:
                if ch == "\n":
                    out.append("\n")
                i += 1
            continue
        if in_str:
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if ch == '"':
                in_str = False
            i += 1
            continue
        if in_char:
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if ch == "'":
                in_char = False
            i += 1
            continue
        if ch == "/" and nxt == "/":
            in_line_comment = True
            i += 2
            continue
        if ch == "/" and nxt == "*":
            in_block_comment = True
            i += 2
            continue
        if ch == '"':
            in_str = True
            out.append(ch)
            i += 1
            continue
        if ch == "'":
            in_char = True
            out.append(ch)
            i += 1
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def is_applogger_call(line: str, match_start: int) -> bool:
    prefix = line[:match_start]
    idx = prefix.rfind("AppLogger.")
    if idx < 0:
        return False
    between = prefix[idx:]
    return "(" in between and ";" not in between


BASELINE_PATH = ROOT_DIR / "scripts" / "hebrew_baseline.json"


def audit_hebrew_in_java():
    hits = []
    for path in iter_app_java_files():
        raw = path.read_text(encoding="utf-8", errors="replace")
        cleaned = strip_java_comments_keep_strings(raw)
        rel = path.relative_to(ROOT_DIR)
        count = 0
        for line in cleaned.splitlines():
            for m in JAVA_STRING_RE.finditer(line):
                if is_applogger_call(line, m.start()):
                    continue
                if HEBREW_CHAR_RE.search(m.group(1)):
                    count += 1
        if count > 0:
            hits.append((str(rel).replace("\\", "/"), count))
    hits.sort(key=lambda x: (-x[1], x[0]))
    return hits


def write_hebrew_baseline(hits):
    import json
    payload = {
        "total": sum(c for _, c in hits),
        "file_count": len(hits),
        "files": {rel: count for rel, count in hits},
    }
    BASELINE_PATH.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return payload


def check_hebrew_against_baseline(hits):
    import json
    if not BASELINE_PATH.exists():
        return []
    baseline = json.loads(BASELINE_PATH.read_text(encoding="utf-8"))
    allowed_files = baseline.get("files", {})
    allowed_total = int(baseline.get("total", 0))
    errors = []
    current_total = sum(c for _, c in hits)
    for rel, count in hits:
        prev = int(allowed_files.get(rel, 0))
        if count > prev:
            errors.append(
                f"Hardcoded Hebrew regression in {rel}: {count} literals (baseline max {prev}). Move new UI strings to strings.xml."
            )
    if current_total > allowed_total and not errors:
        errors.append(
            f"Total hardcoded Hebrew literals ({current_total}) exceeds baseline ({allowed_total})."
        )
    return errors


def main():
    parser = argparse.ArgumentParser(description="Validate repo identity, emojis, strings.xml refs, and i18n")
    parser.add_argument("--strict-hebrew", action="store_true", help="Fail if any Hebrew string literals exist in Java files")
    parser.add_argument("--update-baseline", action="store_true", help="Update scripts/hebrew_baseline.json with current counts")
    args = parser.parse_args()

    defined_strings = load_defined_strings()
    errors = []
    errors.extend(check_repo_and_emojis())
    errors.extend(check_missing_r_strings(defined_strings))

    hebrew_hits = audit_hebrew_in_java()
    total_hebrew = sum(c for _, c in hebrew_hits)
    print(f"Checked {len(defined_strings)} strings.xml entries; Hebrew string literals across Java files: {total_hebrew} (in {len(hebrew_hits)} files)")

    if args.update_baseline:
        write_hebrew_baseline(hebrew_hits)
        print(f"Updated {BASELINE_PATH.relative_to(ROOT_DIR)} (total={total_hebrew}, files={len(hebrew_hits)})")

    if args.strict_hebrew and total_hebrew > 0:
        for rel, count in hebrew_hits[:20]:
            errors.append(f"Hardcoded Hebrew literals ({count}) in {rel}")
    elif not args.update_baseline:
        errors.extend(check_hebrew_against_baseline(hebrew_hits))

    if errors:
        for err in errors:
            print(f"ERROR: {err}", file=sys.stderr)
        sys.exit(1)

    print("check_i18n_and_repo.py PASSED (0 forbidden refs, 0 privacy leaks, 0 emojis, 0 missing R.string refs)")


if __name__ == "__main__":
    main()
