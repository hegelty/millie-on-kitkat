"""Check PR routing, branch names and Conventional Commit subjects."""

import json
import os
import re
import subprocess
from pathlib import Path


BRANCH = re.compile(
    r"(feature|feat|bugfix|fix|hotfix|release|chore|ai|claude|codex|copilot|cursor)/"
    r"[a-z0-9]+(?:[.-][a-z0-9]+)*"
)
SUBJECT = re.compile(r"[A-Za-z][A-Za-z0-9-]*(?:\([^()\r\n]+\))?!?: \S.*")


def check(pr):
    base, head = pr["base"], pr["head"]
    if not SUBJECT.fullmatch(pr["title"]):
        yield "Use a Conventional Commit title, e.g. perf(epub): reuse chapter data"
    if base["ref"] == "main":
        if head["ref"] != "dev" or head["repo"]["id"] != base["repo"]["id"]:
            yield "Release PRs must come from this repository's dev branch."
        return
    if base["ref"] != "dev":
        yield "Target dev for development or main for a release."
        return
    if not BRANCH.fullmatch(head["ref"]):
        yield "Use a Conventional Branch name, e.g. feature/optimize-epub-reader"

    # Ignore merge commits and commits inherited from the target branch.
    commits = subprocess.check_output(
        ["git", "log", "--no-merges", "--format=%h %s", f"{base['sha']}..{head['sha']}"],
        text=True,
    )
    for line in commits.splitlines():
        sha, _, subject = line.partition(" ")
        if not SUBJECT.fullmatch(subject):
            yield f"Commit {sha} needs a Conventional Commit subject."


if __name__ == "__main__":
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text())
    errors = list(check(event["pull_request"]))
    if errors:
        raise SystemExit("\n".join(errors))
