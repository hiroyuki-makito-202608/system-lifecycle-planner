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

現在の画面は、Spring Boot起動後に `http://localhost:18080/` で開く。ローカルでも共通デモ用ログインが必要。ログイン前に免責事項・ライセンスを閲覧できる。ログイン後はダッシュボード、システム・構成要素の管理、対応計画、年度別対応を操作できる。認証情報は`.env`の`DEMO_USERNAME`・`DEMO_PASSWORD`に設定し、Gitには登録しない。

## 開発用 PostgreSQL

Docker Desktopを起動し、リポジトリ直下で次を実行する。

1. `.env.example` を `.env` にコピーし、`POSTGRES_PASSWORD`・`DEMO_USERNAME`・`DEMO_PASSWORD`をローカル用の値に変更する。
2. PostgreSQLを起動する: `docker compose up -d`
3. 起動状態を確認する: `docker compose ps`
4. 停止する: `docker compose down`
5. Spring Bootを起動する: `mvnw.cmd spring-boot:run`

アプリの待受ポートは既定で`18080`。変更する場合は`.env`に`SERVER_PORT=18081`のように追記し、そのポートのURLを開く。設定変更後はSpring Bootを再起動する。

データは名前付きボリュームに保存する。DBデータも削除する場合に限り `docker compose down -v` を実行する。5432番ポートが使用中の場合は `.env` の `POSTGRES_PORT` を空いている番号に変更する。Spring Bootは起動時に `.env` を読み込み、`localhost` と設定値でDBへ接続する。`.env` はGit管理対象外。
