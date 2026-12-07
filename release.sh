#!/bin/bash
# =============================================================================
# Release notes (on dev) and release tags (on beta / master)
# =============================================================================
#
# Usage:
#   ./release.sh              # dev/feature: draft or edit the RELEASE.md entry, commit it
#                             # beta/master: tag the VERSION that was merged in
#   ./release.sh --dry-run    # show what would happen, change nothing
#
# Work merges FORWARD only: dev -> beta -> master, never back (WORKFLOW.md). So everything that
# beta and master carry is written on dev: the VERSION bump (when the work starts) and the
# RELEASE.md entry. beta and master only receive merges and tags:
#
#   dev:    VERSION bumped at the start of the work; this script drafts and commits the notes
#   beta:   tag v<VERSION>-beta (GitHub pre-release)
#   master: tag v<VERSION>      (main release, "Latest")
#
# =============================================================================
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

VERSION=$(tr -d '[:space:]' < VERSION)
BRANCH=$(git branch --show-current)
DATE=$(date +%Y-%m-%d)
RELEASE_FILE="RELEASE.md"
DRY_RUN=false
[ "$1" == "--dry-run" ] && DRY_RUN=true

[ -n "$BRANCH" ] || { echo "Error: detached HEAD"; exit 1; }
[ -f "$RELEASE_FILE" ] || { echo "Error: $RELEASE_FILE not found"; exit 1; }

# versionCode as app/build.gradle computes it
code() { local IFS=.; set -- $1; echo $(( ${1:-0} * 10000 + ${2:-0} * 100 + ${3:-0} )); }

# Highest released version, from the tags (v1.3.3, v1.3.3-beta, ...)
LAST_RELEASED=$(git tag --list 'v[0-9]*' | sed -E 's/^v//; s/-.*$//' | sort -t. -k1,1n -k2,2n -k3,3n | tail -1)

has_entry() { grep -q "^## \[${VERSION}\]" "$RELEASE_FILE"; }

case "$BRANCH" in
# ── beta / master: tag only ─────────────────────────────────────────────────
beta|master)
    if [ "$BRANCH" = master ]; then TAG="v${VERSION}"; else TAG="v${VERSION}-beta"; fi

    if git rev-parse "$TAG" >/dev/null 2>&1; then
        echo "Error: tag $TAG already exists."
        echo "  A new release needs new work on dev, with VERSION bumped there, merged forward."
        exit 1
    fi
    if ! has_entry; then
        echo "Error: $RELEASE_FILE has no entry for [$VERSION]."
        echo "  Release notes are written on dev (./release.sh there) and merged forward."
        exit 1
    fi
    if grep -q "^## \[${VERSION}\] - unreleased" "$RELEASE_FILE"; then
        echo "Error: the [$VERSION] entry is still marked unreleased."
        echo "  Date it on dev (./release.sh there) and merge forward."
        exit 1
    fi
    if [ -n "$(git status --porcelain)" ]; then
        echo "Error: uncommitted changes. beta and master take merges only."
        git status --short
        exit 1
    fi

    echo "Tag:     $TAG"
    echo "Branch:  $BRANCH"
    echo "Commit:  $(git log --oneline -1)"
    if [ "$DRY_RUN" = true ]; then
        echo "--- Dry run: no tag created ---"
        exit 0
    fi
    read -r -p "Create tag $TAG? [Y/n] " response
    [[ "$response" =~ ^[Nn]$ ]] && { echo "Aborted."; exit 1; }
    git tag -a "$TAG" -m "Release $VERSION"
    echo "Tagged: $TAG"
    echo "Push with: ./push-release.sh"
    ;;

# ── dev / feature: release notes ────────────────────────────────────────────
*)
    if [ -n "$LAST_RELEASED" ] && [ "$(code "$VERSION")" -le "$(code "$LAST_RELEASED")" ]; then
        echo "Error: VERSION $VERSION is not above the last release ($LAST_RELEASED)."
        echo "  Bump it for the work first: ./scripts/bump-version.sh [build|minor|major]"
        exit 1
    fi
    if [ -n "$(git status --porcelain | grep -v " $RELEASE_FILE\$")" ]; then
        echo "Error: uncommitted changes. Commit the work before writing its notes."
        git status --short
        exit 1
    fi

    LAST_TAG=$(git describe --tags --abbrev=0 2>/dev/null || true)
    if [ -n "$LAST_TAG" ]; then
        COMMITS=$(git log "${LAST_TAG}..HEAD" --pretty=format:"- %s" --no-merges)
    else
        COMMITS=$(git log --pretty=format:"- %s" --no-merges -20)
    fi
    echo "Commits since ${LAST_TAG:-the start}:"
    echo "$COMMITS"
    echo ""

    if [ "$DRY_RUN" = true ]; then
        echo "--- Dry run ---"
        if has_entry; then echo "Would edit and date the [$VERSION] entry"; else echo "Would add a [$VERSION] - $DATE entry"; fi
        exit 0
    fi

    if has_entry; then
        # Keep the entry; date it if it is still "unreleased"
        sed -i "s/^## \[${VERSION}\] - unreleased\$/## [${VERSION}] - ${DATE}/" "$RELEASE_FILE"
    else
        DRAFT=$(printf '## [%s] - %s\n\n### Changed\n%s\n\n' "$VERSION" "$DATE" "$COMMITS")
        TMPFILE=$(mktemp "$RELEASE_FILE.XXXXXX")
        awk -v draft="$DRAFT" '
            /^---$/ && !inserted { print; print ""; print draft; inserted=1; next }
            { print }
        ' "$RELEASE_FILE" > "$TMPFILE"
        mv "$TMPFILE" "$RELEASE_FILE"
    fi

    EDITOR="${EDITOR:-${VISUAL:-vi}}"
    echo "Sort the entry under ### Added / Changed / Fixed / Removed; drop chores and merge noise."
    read -r -p "Press Enter to open $EDITOR (Ctrl+C to abort)..."
    $EDITOR "$RELEASE_FILE"

    echo ""
    awk "/^## \[${VERSION}\]/{found=1; print; next} /^## \[/{found=0} found{print}" "$RELEASE_FILE"
    read -r -p "Commit these notes for $VERSION on $BRANCH? [Y/n] " response
    [[ "$response" =~ ^[Nn]$ ]] && { echo "Aborted. $RELEASE_FILE is modified but not committed."; exit 1; }
    git add "$RELEASE_FILE"
    git commit -m "Release notes for $VERSION"
    echo "Committed. Land it on beta (pr-beta), then tag there with ./release.sh."
    ;;
esac
