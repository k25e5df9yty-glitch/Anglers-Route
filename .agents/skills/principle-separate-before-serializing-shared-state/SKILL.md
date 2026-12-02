---
name: principle-separate-before-serializing-shared-state
description: "Apply when concurrent actors might write to the same file, branch, key, or state object. Eliminate the sharing first; serialize structurally only when one shared writer is a real invariant."
disable-model-invocation: true
---

# principle-separate-before-serializing-shared-state

Read the [upstream skill](../../pstack-upstream/skills/principle-separate-before-serializing-shared-state/SKILL.md) before applying this workflow. Resolve its relative references and script paths from the upstream skill directory. Use the current session's available tools and permissions for any host-specific steps.
