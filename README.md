# システム運用ライフサイクル・対応計画支援Webアプリ

卒業制作として、システムの構成要素やライフサイクル情報を管理し、EOL対応や更新計画を支援するWebアプリを制作する。

## プロジェクト資料

- [企画提案書](docs/企画提案書.md)
- [要件定義書（初稿）](docs/要件定義書.md)
- [システム構成書（初稿）](docs/システム構成書.md)
- [DB設計書（初稿）](docs/DB設計書.md)
- [スケジュール](docs/スケジュール.md)
- [WBS・予実管理](docs/WBS.md)
- [決定事項・週次振り返り](docs/決定事項.md)

方針・計画・設計に関する資料は `docs/` にまとめる。

初回UIミニマム版の画面は、Spring Boot起動後に `http://localhost:8080/` で開く。ダッシュボード、システム一覧・詳細、構成要素詳細を固定の仮データで表示し、システム名検索と画面遷移を確認できる。年度別対応一覧では、年度切替、月間スケジュールと一覧の切替、システム・状況の絞り込みを仮データで確認できる。登録・保存は最終版の工程で実装する。`/api/status` はREST API雛形の状態確認用。初回版のログインは設けず、最終版の認証は後続工程で実装する。

## 開発用 PostgreSQL

Docker Desktopを起動し、リポジトリ直下で次を実行する。

1. `.env.example` を `.env` にコピーし、`POSTGRES_PASSWORD` をローカル用の値に変更する。
2. PostgreSQLを起動する: `docker compose up -d`
3. 起動状態を確認する: `docker compose ps`
4. 停止する: `docker compose down`
5. Spring Bootを起動する: `mvnw.cmd spring-boot:run`

データは名前付きボリュームに保存する。DBデータも削除する場合に限り `docker compose down -v` を実行する。5432番ポートが使用中の場合は `.env` の `POSTGRES_PORT` を空いている番号に変更する。Spring Bootは起動時に `.env` を読み込み、`localhost` と設定値でDBへ接続する。`.env` はGit管理対象外。
