---
name: principle-guard-the-context-window
description: "Apply when context is filling up: large outputs, long files, repeated reads, fan-out planning. Route bulk to subagents; keep summaries in the main thread, not raw payloads."
disable-model-invocation: true
---

# principle-guard-the-context-window

Read the [upstream skill](../../pstack-upstream/skills/principle-guard-the-context-window/SKILL.md) before applying this workflow. Resolve its relative references and script paths from the upstream skill directory. Use the current session's available tools and permissions for any host-specific steps.
