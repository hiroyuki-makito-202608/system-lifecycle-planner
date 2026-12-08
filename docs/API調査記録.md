# API調査記録

## 製品・サイクル確認（2026/12/07）

以下は2026/12/07に確認した応答の記録であり、現在のAPI値を保証するものではない。デモ対象の決定は[決定事項.md](./決定事項.md)、作業の予実は[WBS.md](./WBS.md)を参照する。

- 使用する経路はendoflife.date公式API **v1**。旧v0は公式ドキュメントで非推奨とされている。製品応答のURLは [Amazon Linux](https://endoflife.date/api/v1/products/amazon-linux/) と [PostgreSQL](https://endoflife.date/api/v1/products/postgresql/)。どちらもHTTP 200、`schema_version` は `1.2.1`、確認した応答の `generated_at` は `2026-12-07T00:08:06+00:00`。
- 製品slugは `amazon-linux` と `postgresql`。サイクルは応答の `result.releases[].name` にあり、Amazon Linuxには `2023` と `2`、PostgreSQLには `18`、`17` などがある。12/7の合意により、直近のデモ対象はAmazon Linux `2023` とPostgreSQL `18` とする。
- Amazon Linux `2023` は `eoasFrom=2027-06-30`、`eolFrom=2029-06-30`。PostgreSQL `18` は `eoasFrom=null`、`eolFrom=2030-11-14`。前者の標準サポート終了とEOLは別の日付として扱う。後者の `eoasFrom=null` を終了済みと解釈しない。
- 取得した応答の `last_modified` はAmazon Linuxが `2026-12-05T00:06:29+00:00`、PostgreSQLが `2026-11-20T08:41:59+00:00`。これらはAPIが返した更新時刻であり、アプリが取得した日時 `fetched_at` とは区別する。
- Ⅱの実装時にはv1の `result.releases[]`、`eolFrom`、`eoasFrom` を読み取る。現行DB設計の製品slug、サイクル名、製品ごとのJSONBキャッシュで保持できる。APIの値を画面に出す際は取得元と取得日時を併記する。
- OS・ミドルウェアのデモ対象は後段で追加を検討する。具体的な製品・サイクルと確認時期は未確定で、必須機能・検証・提出準備の進捗に合わせて決める。

## Issue #4の実装確認（2026/12/08）

- 公式v1の製品一覧 `https://endoflife.date/api/v1/products/` は `result[]` に `name`（slug）、`label`、`aliases` を返す。これらを製品検索に使用する。確認時の一覧総数は490件であり、恒久的な件数ではない。
- 製品詳細の `result.releases[]` に `name`、`eolFrom`、`eoasFrom` がある。PostgreSQL `18` はEOL日 `2030-11-14`、Amazon Linux `2023` はEOL日 `2029-06-30`・サポート終了日 `2027-06-30` をローカルAPI経由で確認した。
- この記録は確認時点の値。実画面では取得元と取得日時を併記し、API取得失敗時の保存済み／固定データ代替はIssue #5の対象とする。

## 固定代替データ（2026/12/08に実装）

- [lifecycle-fallback.json](../src/main/resources/lifecycle-fallback.json) に、2026/12/07確認のAmazon Linux `2023` とPostgreSQL `18` の系列・期限値のみを固定した。出典は各製品の公式v1応答で、確認時刻を併記する。
- 固定代替は該当製品の正常保存データがなく、API取得にも失敗した場合に限る。固定値を最新情報として表示しない。その他の製品・系列については固定代替値を推測しない。
