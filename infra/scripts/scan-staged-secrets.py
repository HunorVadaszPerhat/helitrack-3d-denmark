#!/usr/bin/env python3
"""
HeliTrack 3D Denmark - Staged Git Diff Secret Scanner (Sub-Task 1.1.4, HT-PLT-02)

Zero-dependency Python 3 fallback scanner invoked by `.githooks/pre-commit` so secret
scanning works on every developer workstation and air-gapped machine even when
external binaries like `gitleaks` are not installed.
"""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import PurePosixPath

# Files that must never be staged under any circumstance.
FORBIDDEN_FILE_PATTERNS: tuple[re.Pattern[str], ...] = (
    re.compile(r"(^|/)\.env$"),
    re.compile(r"(^|/)\.env\.local$"),
    re.compile(r"\.secret$"),
    re.compile(r"\.(pem|key|p12|pfx|jks|keystore)$"),
    re.compile(r"(^|/)id_(rsa|dsa|ecdsa|ed25519)$"),
)

# High-confidence secret patterns checked against every added line in the staged diff.
SECRET_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    ("AWS Access Key ID", re.compile(r"\b(?:AKIA|ASIA)[0-9A-Z]{16}\b")),
    ("GitHub Personal Access Token", re.compile(r"\bgh[pousr]_[A-Za-z0-9]{20,}\b")),
    ("GitHub Fine-Grained Token", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b")),
    ("Google API Key", re.compile(r"\bAIza[0-9A-Za-z\-_]{35}\b")),
    ("Slack Token", re.compile(r"\bxox[baprs]-[A-Za-z0-9-]{10,}\b")),
    ("Secret API Key (sk- / sk_live / sk_test)", re.compile(r"\b(?:sk-[A-Za-z0-9_-]{20,}|sk_(?:live|test)_[A-Za-z0-9_-]{16,})\b")),
    ("Private Key Header", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA |PGP )?PRIVATE KEY-----")),
    ("JWT Token", re.compile(r"\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b")),
    (
        "Credential / API Key Assignment",
        re.compile(
            r"""(?i)([A-Za-z0-9_-]*(?:api[_-]?key|api[_-]?secret|client[_-]?secret|access[_-]?token|auth[_-]?token|secret[_-]?key|opensky[_-]?client[_-]?secret|cesium[_-]?ion[_-]?token|password|passwd))\s*[:=]\s*(?:["']([A-Za-z0-9_\-./+@]{8,})["']|([A-Za-z0-9_\-./+@]{8,})(?![A-Za-z0-9_\-./+@]*\())"""
        ),
    ),
)

# Non-secret placeholders, code identifiers, and file-path references allowed in assignments.
ALLOWED_VALUE_PATTERNS: tuple[re.Pattern[str], ...] = (
    re.compile(r"^/run/secrets/[A-Za-z0-9_.-]+$"),
    re.compile(r"^\$\{[A-Za-z0-9_]+(?::-[^}]*)?\}$"),
    re.compile(r"^(?:changeme|change-me|placeholder|example|replace-me|your-[a-z0-9-]+|password|passwd|passwordfile)$", re.IGNORECASE),
    re.compile(r"^<[^>]+>$"),
)

# Scanner definitions themselves contain regex literals and are skipped for content regex matching.
SCANNER_SELF_PATHS = frozenset({
    "infra/scripts/scan-staged-secrets.py",
    ".gitleaks.toml",
})


def run_git(*args: str) -> str:
    result = subprocess.run(
        ["git", *args],
        check=True,
        capture_output=True,
        text=True,
        errors="replace",
    )
    return result.stdout


def is_forbidden_file(path: str) -> bool:
    posix_path = PurePosixPath(path).as_posix()
    if posix_path == ".env.example" or posix_path.startswith("infra/config/"):
        return False
    return any(pattern.search(posix_path) for pattern in FORBIDDEN_FILE_PATTERNS)


def redact(value: str) -> str:
    if len(value) <= 8:
        return "***REDACTED***"
    return f"{value[:4]}...{value[-2:]} (redacted)"


def scan_staged() -> list[str]:
    findings: list[str] = []

    staged_files = [
        line for line in run_git("diff", "--cached", "--name-only", "--diff-filter=ACMR").splitlines()
        if line.strip()
    ]

    for path in staged_files:
        if is_forbidden_file(path):
            findings.append(f"[FORBIDDEN FILE] {path}: secret or local environment file must not be committed.")

    diff_output = run_git("diff", "--cached", "--unified=0", "--no-color", "--diff-filter=ACMR")
    current_file: str | None = None
    current_line = 0

    for raw_line in diff_output.splitlines():
        if raw_line.startswith("+++ b/"):
            current_file = raw_line[6:]
            continue
        if raw_line.startswith("@@ "):
            match = re.search(r"\+(\d+)", raw_line)
            current_line = int(match.group(1)) - 1 if match else 0
            continue
        if not raw_line.startswith("+") or raw_line.startswith("+++"):
            continue

        current_line += 1
        if current_file is None or current_file in SCANNER_SELF_PATHS:
            continue

        added_line = raw_line[1:]
        for rule_name, pattern in SECRET_PATTERNS:
            for match in pattern.finditer(added_line):
                if rule_name == "Credential / API Key Assignment":
                    lhs_name, quoted_val, unquoted_val = match.groups()
                    if unquoted_val is not None and unquoted_val.lower() == lhs_name.lower():
                        # Ignore self-referential code assignments such as `clientSecret = clientSecret != null ? ...`
                        continue
                    secret_candidate = quoted_val if quoted_val is not None else unquoted_val
                else:
                    groups = [g for g in match.groups() if g is not None]
                    secret_candidate = groups[0] if groups else match.group(0)
                if any(allowed.match(secret_candidate) for allowed in ALLOWED_VALUE_PATTERNS):
                    continue
                findings.append(
                    f"[{rule_name}] {current_file}:{current_line} -> matched {redact(secret_candidate)}"
                )

    return findings


def main() -> int:
    findings = scan_staged()
    if findings:
        print("COMMIT BLOCKED (HT-PLT-02): Potential secret(s) detected in staged changes:", file=sys.stderr)
        for item in findings:
            print(f"  - {item}", file=sys.stderr)
        print(
            "\nMove credentials to gitignored files under infra/secrets/ (mounted at /run/secrets/) "
            "and unstage the offending content.",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
