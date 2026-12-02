# PR 作成前の独立レビューゲート

レビュー担当者が承認した HEAD とベースの組み合わせを GitHub Checks に記録する。PR 作成ワークフローは、設定されたレビュー専用 App の成功チェックを確認してから PR 作成用トークンを発行する。どちらかのブランチが進んだ場合は、新しい組み合わせでレビューを行う。

## GitHub で初回設定する

| 設定先 | 設定 |
| --- | --- |
| レビュー専用 GitHub App | このリポジトリにのみインストール。Contents は読み取り、Checks は書き込み。PR 作成用 App とは別の App を使う。 |
| Actions のリポジトリ変数 | `PSTACK_REVIEW_APP_ID` にレビュー専用 App の数値 ID を登録。 |
| Environment `pstack-independent-review` | デプロイを `main` に限定し、独立レビュー結果を確認する人を Required reviewers に設定。`Prevent self-review` を有効にし、管理者による保護ルールのバイパスを無効にする。ここに `PSTACK_REVIEW_APP_PRIVATE_KEY` を登録。 |
| Environment `pstack-pr-creation` | デプロイを `main` に限定。ここに `PSTACK_APP_PRIVATE_KEY` を登録し、移行後にリポジトリレベルの同名シークレットを削除。 |
| Actions のリポジトリ変数 | 既存の `PSTACK_APP_ID` を使う。 |

Environment を作成してブランチ制限と承認者を設定してから、秘密鍵を登録する。レビュー用秘密鍵はレビュー Environment にのみ置く。PR 作成用の鍵がリポジトリレベルに残る間は、別のワークフローもその鍵を使える。

## レビュー結果を記録して PR を開く

1. 作業ブランチを push する。レビュー担当者に HEAD とベースの SHA を伝え、差分と検証結果を確認してもらう。
2. 実装側のアカウントが Actions の **Record independent review** を `main` から実行する。確認済みの HEAD、ベースブランチ名、ベース SHA を入力する。起動者とも実装担当者とも別の承認者が、実行名に表示された HEAD、ベース名、ベース SHA を独立レビュー結果と照合して承認する。
3. **Create pull request as Pstack GitHub App** を `main` から実行する。作業ブランチ名、同じ HEAD SHA、タイトル、本文を入力する。依存する PR では、レビューに使ったベースブランチ名も入力する。

このゲートは Bot の PR 作成経路に適用する。GitHub の画面や別の認証からの PR 作成、PR 作成後の push、マージ時の人間による Approve は GitHub の権限と Ruleset で管理する。
