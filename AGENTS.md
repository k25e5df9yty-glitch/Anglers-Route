# Anglers-Route のブランチ運用

- `main` を trunk とする。独立した変更は最新の `main` から作業ブランチを切り、変更ごとに Git worktree を分ける。PR のベースは `main` とする。
- PR は単独でレビュー・検証できる変更単位にする。未マージの先行 PR に依存するときだけ、その PR のブランチをベースにし、依存先を PR に明記する。
- 依存する PR は親から順にマージする。親のマージ後、次の PR のベースを `main` に変更し、最新の `main` に載せ直して、マージ前に差分と検証結果を確認する。

Pstack の手順は [Opening a PR](.agents/pstack-upstream/skills/poteto-mode/playbooks/opening-a-pr.md) と [Shipping](.agents/pstack-upstream/skills/poteto-mode/playbooks/shipping.md) を参照する。
