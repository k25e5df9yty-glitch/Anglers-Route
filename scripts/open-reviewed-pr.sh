#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 3 ]]; then
    echo 'Usage: scripts/open-reviewed-pr.sh REVIEW_JSON TITLE BODY_FILE' >&2
    exit 2
fi

review_file=$1
title=$2
body_file=$3
repo=k25e5df9yty-glitch/Anglers-Route
if [[ ! -s "$body_file" || -z "$title" || -n "$(git status --porcelain)" ]]; then
    echo 'PR title, body, and a clean worktree are required.' >&2
    exit 1
fi

head_branch="$(git symbolic-ref --short HEAD)"
head_sha="$(git rev-parse HEAD)"
base_branch="$(jq -er 'select(.verdict == "pass") | .base | strings' "$review_file")"
reviewed_base="$(jq -er '.base_sha | strings | select(test("^[a-f0-9]{40}$"))' "$review_file")"
reviewed_head="$(jq -er '.head_sha | strings' "$review_file")"
git check-ref-format "refs/heads/$base_branch"

if [[ "$head_sha" != "$reviewed_head" || "$head_branch" == main || "$head_branch" == "$base_branch" ]]; then
    echo 'The independent review does not cover this working branch HEAD.' >&2
    exit 1
fi

remote_head="$(gh api "repos/$repo/git/ref/heads/$head_branch" --jq '.object.sha')"
remote_base="$(gh api "repos/$repo/git/ref/heads/$base_branch" --jq '.object.sha')"
if [[ "$remote_head" != "$reviewed_head" || "$remote_base" != "$reviewed_base" ]]; then
    echo 'Remote HEAD or base changed. Push the reviewed HEAD or rerun independent review.' >&2
    exit 1
fi

jq -n --arg head "$head_branch" --arg sha "$reviewed_head" --arg base "$base_branch" \
    --arg base_sha "$reviewed_base" --arg title "$title" --rawfile body "$body_file" \
    '{head:$head,sha:$sha,base:$base,base_sha:$base_sha,title:$title,body:$body}' |
    gh workflow run create-pr.yml --repo "$repo" --ref main --json
