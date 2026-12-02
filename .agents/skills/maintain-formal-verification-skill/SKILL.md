---
name: maintain-formal-verification-skill
description: "Bring a project's formal verification back in line with the code after the code changes: find the commits that touched verified code, update the model, harness, or properties to describe the code as it is now, rerun, and say whether each failure is drift in the verification or a bug in the code. Use for /maintain-formal-verification-skill, \"is the model still true to the code\", or after merges and refactors that touched verified code without rechecking it."
disable-model-invocation: true
---

# maintain-formal-verification-skill

Read the [upstream skill](../../pstack-upstream/skills/maintain-formal-verification-skill/SKILL.md) before applying this workflow. Resolve its relative references and script paths from the upstream skill directory. Use the current session's available tools and permissions for any host-specific steps.
