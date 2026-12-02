# Anglers-Route の開発手順

## 作業前に Pstack を読む

1. 調査や編集を始める前に、毎回 [Pstack の poteto-mode](.agents/pstack-upstream/skills/poteto-mode/SKILL.md) を読む。
2. 作業に該当する playbook とスキルの本文を開き、その手順に沿って進める。Codex では、利用できるツールで該当する手順を行う。
3. PR を作成または更新するときは、[Opening a PR](.agents/pstack-upstream/skills/poteto-mode/playbooks/opening-a-pr.md) を読み、タイトル、本文の見出し順、影響範囲、検証結果を確認する。

## ブランチ運用

- `main` を trunk とする。独立した変更は最新の `main` から作業ブランチを切り、変更ごとに Git worktree を分ける。PR のベースは `main` とする。
- PR は単独でレビュー・検証できる変更単位にする。未マージの先行 PR に依存するときだけ、その PR のブランチをベースにし、依存先を PR に明記する。
- 依存する PR は親から順にマージする。親のマージ後、次の PR のベースを `main` に変更し、最新の `main` に載せ直して、マージ前に差分と検証結果を確認する。

## PR 作成前のレビューループ

1. PR のベースから最終コミットまでの差分を、実装に関わっていないエージェントにレビューしてもらう。期待する動作、回帰、検証不足、公開してはいけない情報を確認する。
2. 指摘を再現または検証し、対応が必要なものを修正する。該当するチェックを再実行し、修正後の差分を再レビューする。未解決の指摘や検証できなかった項目は明記する。
3. マージを妨げる指摘が解消し、最終 SHA のレビューと検証が揃ったら、PR 本文に結果を記録する。作業ブランチを push し、独立レビュー担当者が合格した差分を記録してから、`main` の [PR 作成ワークフロー](.github/workflows/create-pr.yml) にブランチ名、検証した HEAD の SHA、タイトル、本文を渡す。依存する PR ではベースブランチも渡す。

独立レビューを実施できない場合は、自己レビューを独立レビューとして扱わず、PR を開く前に状況を報告する。GitHub 上の Approve は人間が行う。ゲートの設定と実行手順は [独立レビューゲート](docs/independent-review.md) を参照する。

Pstack の手順は [Opening a PR](.agents/pstack-upstream/skills/poteto-mode/playbooks/opening-a-pr.md) と [Shipping](.agents/pstack-upstream/skills/poteto-mode/playbooks/shipping.md) を参照する。
