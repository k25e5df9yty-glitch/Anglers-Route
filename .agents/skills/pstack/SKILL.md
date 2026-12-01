---
name: pstack
description: Apply Pstack's change-impact, minimal-scope, and direct-verification practices to Android development and build-environment tasks in Anglers-Route.
---

# Pstack for Anglers-Route

This project skill adapts Pstack 0.15.50 from [cursor/plugins](https://github.com/cursor/plugins/tree/49bee94fc8ff73daa26479d9e228131f4ade5d49/pstack). The upstream excerpts in `references/` are included under the MIT license in `LICENSE`.

- For a proposed addition, use [Subtract Before You Add](references/principle-subtract-before-you-add.md). Start with the smallest change that solves the observed problem.
- For a review or a change to existing behavior, use [Blast Radius](references/blast-radius.md) to identify affected callers and the assumptions that need a direct check.
- Before reporting completion, use [Prove It Works](references/principle-prove-it-works.md). Run the relevant Android CLI command, Gradle task, or device check when the project and device are available. Report the checks actually run and any concrete blockers.

Apply these practices within the current task's scope and permissions. For this integration, perform the checks in Codex using the available local tools. The linked upstream documents are references for these practices.
