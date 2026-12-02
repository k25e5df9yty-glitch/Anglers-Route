# Anglers-Route の開発手順

## 作業前に Pstack を読む

1. 調査や編集を始める前に、毎回 [Pstack の poteto-mode](.agents/pstack-upstream/skills/poteto-mode/SKILL.md) を読む。
2. 作業に該当する playbook とスキルの本文を開き、その手順に沿って進める。Codex では、利用できるツールで該当する手順を行う。
3. PR を作成または更新するときは、[Opening a PR](.agents/pstack-upstream/skills/poteto-mode/playbooks/opening-a-pr.md) を読み、タイトル、本文の見出し順、影響範囲、検証結果を確認する。

## ブランチ運用

- `main` を trunk とする。独立した変更は最新の `main` から作業ブランチを切り、変更ごとに Git worktree を分ける。PR のベースは `main` とする。
- PR は単独でレビュー・検証できる変更単位にする。未マージの先行 PR に依存するときだけ、その PR のブランチをベースにし、依存先を PR に明記する。
- 依存する PR は親から順にマージする。親のマージ後、次の PR のベースを `main` に変更し、最新の `main` に載せ直して、マージ前に差分と検証結果を確認する。

作業ブランチを push したら、`main` の [PR 作成ワークフロー](.github/workflows/create-pr.yml) を起動する。ブランチ名、検証した HEAD の SHA、タイトル、本文を渡す。PR は GitHub App 名義で作成される。

Pstack の手順は [Opening a PR](.agents/pstack-upstream/skills/poteto-mode/playbooks/opening-a-pr.md) と [Shipping](.agents/pstack-upstream/skills/poteto-mode/playbooks/shipping.md) を参照する。
