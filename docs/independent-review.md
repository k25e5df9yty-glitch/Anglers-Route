# Cloud で行う PR 作成前レビュー

Codex Cloud 内で、実装に関わっていないエージェントがレビューする。指摘を修正したら再検証し、最終 HEAD とベースの組み合わせを再レビューする。

1. 独立レビュアーが合格を報告したら、その結果を次の形式の JSON に記録する。レビュー結果と PR 本文の原稿は作業ツリー外に置く。
2. レビュー済みの作業ブランチを push する。Cloud で最新版の `main` からゲートを取得し、下記のコマンドで実行する。ローカル HEAD とリモートの HEAD・ベースがレビュー記録と一致するときだけ、`main` の PR 作成ワークフローを起動する。
3. GitHub Actions は HEAD とベースを再確認し、`pstack-dev[bot]` 名義で PR を作成する。最終 Approve は人間が行う。

作業ブランチのディレクトリで、保護された `main` にあるゲートを実行する。

```bash
(
    set -e
    gate="$(mktemp)"
    trap 'rm -f "$gate"' EXIT
    git fetch origin main
    git show FETCH_HEAD:scripts/open-reviewed-pr.sh > "$gate"
    bash "$gate" "$review_json" "$title" "$body_file"
)
```

レビュー記録の形式は次のとおり。

```json
{
  "verdict": "pass",
  "base": "main",
  "base_sha": "<レビュー時点のベースの40桁のSHA>",
  "head_sha": "<レビューしたHEADの40桁のSHA>"
}
```

Cloud のゲートはレビュー記録とコミットの一致を確認する。独立レビューの実施は Codex の作業手順で担保する。GitHub Actions を直接起動する権限は別途 GitHub 側で管理する。

## GitHub の設定

`pstack-pr-creation` Environment は `main` 限定のまま使う。`PSTACK_APP_ID` は Repository variable、`PSTACK_APP_PRIVATE_KEY` は同 Environment の secret に置く。

Cloud ゲートへの切り替え後は、レビュー専用 App と `pstack-independent-review` Environment は PR 作成経路で使われない。GitHub Actions から GPT を呼び出す API キーは不要。
