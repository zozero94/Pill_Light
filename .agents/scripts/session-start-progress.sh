#!/usr/bin/env bash
set -euo pipefail

# Read and discard hook stdin payload to avoid broken pipe.
cat >/dev/null || true

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"

python3 - "$ROOT" <<'PY'
import json
import re
import subprocess
import sys
from pathlib import Path

root = Path(sys.argv[1])
progress_path = root / "docs" / "PROGRESS.md"
if not progress_path.is_file():
    print("{}")
    sys.exit(0)

progress_text = progress_path.read_text(encoding="utf-8").strip()

def run_git(args: list[str]) -> str:
    try:
        res = subprocess.run(
            ["git", "-C", str(root), *args],
            capture_output=True,
            text=True,
            timeout=5,
            check=False,
        )
        if res.returncode == 0:
            return res.stdout.strip()
    except Exception:
        pass
    return ""

def format_limited(label: str, items: list[str], limit: int = 10) -> str:
    shown = ", ".join(items[:limit])
    extra = f" 외 {len(items) - limit}건" if len(items) > limit else ""
    return f"- {label} ({len(items)}건): {shown}{extra}"

def collect_hygiene_warnings() -> list[str]:
    warnings: list[str] = []
    tracked = run_git(["ls-files"]).splitlines()
    untracked = run_git(["ls-files", "--others", "--exclude-standard"]).splitlines()
    all_files = sorted({p for p in (*tracked, *untracked) if p})

    html_files = [
        p for p in all_files if Path(p).suffix.lower() in {".html", ".htm"}
    ]
    if html_files:
        warnings.append(format_limited("저장소 내 HTML 파일", html_files))

    junk_files = [
        p
        for p in all_files
        if Path(p).name == ".DS_Store"
        or Path(p).suffix.lower() in {".swp", ".tmp", ".bak"}
    ]
    if junk_files:
        warnings.append(format_limited("임시·찌꺼기 파일", junk_files))

    doc_candidates = [
        root / "README.md",
        root / "AGENTS.md",
        root / "design" / "DESIGN.md",
        *sorted((root / "docs").glob("*.md")),
        *sorted((root / "docs" / "lessons").glob("*.md")),
    ]
    link_pattern = re.compile(r"(?<!!)\[[^\]]+\]\(([^)]+)\)")
    skip_prefixes = ("http://", "https://", "mailto:", "#", "file://")
    broken_links: list[str] = []
    for doc in doc_candidates:
        if not doc.is_file():
            continue
        in_fence = False
        try:
            lines = doc.read_text(encoding="utf-8").splitlines()
        except Exception:
            continue
        rel_doc = doc.relative_to(root).as_posix()
        for line in lines:
            if line.lstrip().startswith("```"):
                in_fence = not in_fence
                continue
            if in_fence:
                continue
            for match in link_pattern.finditer(line):
                raw_target = match.group(1).strip().split()[0].strip("<>")
                if not raw_target or raw_target.startswith(skip_prefixes):
                    continue
                target_path = raw_target.split("#", 1)[0].split("?", 1)[0]
                if not target_path:
                    continue
                if not (doc.parent / target_path).exists():
                    broken_links.append(f"{rel_doc} -> {raw_target}")

    if broken_links:
        warnings.append(format_limited("깨진 로컬 마크다운 링크", broken_links))

    return warnings

recent_commits = run_git(["log", "-n", "3", "--oneline"])
git_status = run_git(["status", "--short"])
hygiene_warnings = collect_hygiene_warnings()

parts = [
    "[PillLight 세션 시작 컨텍스트]",
    progress_text,
]
if recent_commits:
    parts.append("## 최근 커밋 (git log -n 3)\n" + recent_commits)
if git_status:
    parts.append("## 작업 트리 변경 (git status --short)\n" + git_status)
if hygiene_warnings:
    parts.append("## 저장소 위생 경고 (정리 필요)\n" + "\n".join(hygiene_warnings))

payload = {
    "injectSteps": [
        {
            "systemMessage": {
                "systemMessage": "\n\n".join(parts)
            }
        }
    ]
}
print(json.dumps(payload, ensure_ascii=False))
PY
