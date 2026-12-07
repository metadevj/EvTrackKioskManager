#!/bin/bash
# Set up a developer's personal Claude Code folder (.claude/, git-ignored) from the shared one (claude/,
# see claude/index.md).
#
# Usage:
#   scripts/setup_claude.sh            # link the shared commands, agents and skills, and wire the hooks
#   scripts/setup_claude.sh --check    # only report; change nothing
#
# Claude Code loads commands, agents and skills only from .claude/, and .claude/ is never committed, so each
# developer runs this once after cloning, and again after pulling a new shared command, agent, skill or hook:
#   claude/commands/<name>.md          -> .claude/commands/<name>.md
#   claude/agents/<name>.md            -> .claude/agents/<name>.md
#   claude/skills/<name>/ (SKILL.md)   -> .claude/skills/<name>
#   claude/hooks/settings.json         -> merged into .claude/settings.json (our hooks replaced, the rest kept)
# Links are relative. A link of ours whose shared file is gone is removed; a real file in the way is left alone
# and reported. An old whole-folder link .claude/skills -> ../claude/skills is replaced by per-skill links.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

CHECK=false
case "${1:-}" in
  "") ;;
  --check) CHECK=true ;;
  -h|--help) sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
  *) echo "usage: $0 [--check]" >&2; exit 2 ;;
esac

linked=0; made=0; problems=0
note() { printf '  %-10s %s\n' "$1" "$2"; }

link() {
  local src="$1" dst="$2" rel="../../$1"
  if [ -L "$dst" ]; then
    if [ "$(readlink "$dst")" = "$rel" ]; then linked=$((linked + 1)); note ok "$dst"; return; fi
    if $CHECK; then problems=$((problems + 1)); note stale "$dst -> $(readlink "$dst")"; return; fi
    rm "$dst"
  elif [ -e "$dst" ]; then
    problems=$((problems + 1)); note "in the way" "$dst is a real file or folder, left alone"; return
  fi
  if $CHECK; then problems=$((problems + 1)); note missing "$dst"; return; fi
  mkdir -p "$(dirname "$dst")"
  ln -s "$rel" "$dst"
  made=$((made + 1)); note linked "$dst -> $src"
}

prune() {
  local dir="$1" l
  [ -d "$dir" ] && [ ! -L "$dir" ] || return 0
  for l in "$dir"/*; do
    [ -L "$l" ] || continue
    case "$(readlink "$l")" in ../../claude/*) ;; *) continue ;; esac
    [ -e "$l" ] && continue
    if $CHECK; then problems=$((problems + 1)); note dangling "$l"; else rm "$l"; note removed "$l"; fi
  done
}

echo "Claude setup in $ROOT"
shopt -s nullglob

# The old setup linked the whole skills folder; per-skill links would then be written into claude/skills.
if [ -L .claude/skills ]; then
  if $CHECK; then problems=$((problems + 1)); note old ".claude/skills is a whole-folder link (run without --check)"
  else rm .claude/skills; note replaced ".claude/skills whole-folder link"; fi
fi

echo "commands:"
for f in claude/commands/*.md; do [ "$(basename "$f")" = README.md ] || link "$f" ".claude/commands/$(basename "$f")"; done
prune .claude/commands

echo "agents:"
for f in claude/agents/*.md; do [ "$(basename "$f")" = README.md ] || link "$f" ".claude/agents/$(basename "$f")"; done
prune .claude/agents

echo "skills:"
for d in claude/skills/*/; do
  d="${d%/}"; [ -f "$d/SKILL.md" ] || continue
  [ -L .claude/skills ] && $CHECK && continue
  link "$d" ".claude/skills/$(basename "$d")"
done
prune .claude/skills

echo "hooks:"
# Merge claude/hooks/settings.json's hooks into .claude/settings.json: entries whose command runs a script in
# claude/hooks/ are ours and replaced; everything else is kept.
result=$(python3 -I - "$CHECK" <<'PY'
import json, os, sys
check = sys.argv[1] == "true"
shared = json.load(open("claude/hooks/settings.json"))["hooks"]
path = ".claude/settings.json"
mine = json.load(open(path)) if os.path.exists(path) else {}
hooks = mine.get("hooks", {})
ours = lambda e: any("claude/hooks/" in h.get("command", "") for h in e.get("hooks", []))
merged = dict(hooks)
for event, entries in shared.items():
    merged[event] = [e for e in hooks.get(event, []) if not ours(e)] + entries
if merged == hooks:
    print("ok"); sys.exit()
if check:
    print("missing"); sys.exit()
mine["hooks"] = merged
os.makedirs(".claude", exist_ok=True)
tmp = path + ".new"
json.dump(mine, open(tmp, "w"), indent=2); open(tmp, "a").write("\n")
os.replace(tmp, path)
print("merged")
PY
)
case "$result" in
  ok) linked=$((linked + 1)); note ok "claude/hooks/settings.json (in .claude/settings.json)" ;;
  missing) problems=$((problems + 1)); note missing "claude/hooks/settings.json not merged into .claude/settings.json" ;;
  merged) made=$((made + 1)); note merged "claude/hooks/settings.json into .claude/settings.json" ;;
esac

echo
if $CHECK; then
  echo "$linked in place, $problems to fix."
  [ "$problems" -eq 0 ]
else
  echo "$linked already in place, $made set up now, $problems left alone."
  [ "$made" -gt 0 ] && echo "Start a new Claude Code session to pick up the hooks, commands, agents and skills."
  grep -qs superpowers ~/.claude/settings.json .claude/settings.json \
    || echo "Also install the Superpowers plugin once: /plugin install superpowers@claude-plugins-official"
  exit 0
fi
