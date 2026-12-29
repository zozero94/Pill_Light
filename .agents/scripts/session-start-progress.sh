#!/usr/bin/env bash
set -euo pipefail

# Read and discard hook stdin payload to avoid broken pipe.
cat >/dev/null || true

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"

python3 - "$ROOT" <<'PY'
import json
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

recent_commits = run_git(["log", "-n", "3", "--oneline"])
git_status = run_git(["status", "--short"])

parts = [
    "[PillLight 세션 시작 컨텍스트]",
    progress_text,
]
if recent_commits:
    parts.append("## 최근 커밋 (git log -n 3)\n" + recent_commits)
if git_status:
    parts.append("## 작업 트리 변경 (git status --short)\n" + git_status)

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
