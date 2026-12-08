# DB設計書（初稿）

本書は[要件定義書.md](./要件定義書.md)と[決定事項.md](./決定事項.md)に基づく。初回スキーマはFlyway V1～V2、メモはV3、複数作業予定はV4で実装した。既存マイグレーションは書き換えない。

## 1. 設計方針

- PostgreSQL 18を使用し、スキーマ変更はFlywayのSQLマイグレーションで管理する。
- 主キーは単一DBのアプリ内識別子として `BIGINT GENERATED ALWAYS AS IDENTITY` を基本案とする。
- 日付のみで扱う期限・予定日は `DATE`、記録日時はタイムゾーンを持つ `TIMESTAMPTZ` とする。
- EOL対応期限と実施予定日は別の項目にする。対応状況は作業予定の状態から導出し、二重保存しない。
- endoflife.dateの取得キャッシュと、製品ごとの手入力情報は別に保存する。

## 2. ER図（初期案）

```mermaid
erDiagram
    SYSTEMS ||--o{ COMPONENTS : contains
    COMPONENTS ||--o{ COMPONENT_DEPENDENCIES : depends_from
    COMPONENTS ||--o{ COMPONENT_DEPENDENCIES : depends_on
    LIFECYCLE_API_CACHE o|--o{ COMPONENTS : supplies
    SYSTEMS ||--o{ SYSTEM_DEPENDENCIES : depends_from
    SYSTEMS ||--o{ SYSTEM_DEPENDENCIES : depends_on
    COMPONENTS ||--o| RESPONSE_PLANS : has
    RESPONSE_PLANS ||--|{ PLAN_CHECK_ITEMS : includes
    RESPONSE_PLANS ||--o{ PLANNED_WORK_ITEMS : schedules
    SYSTEMS {
        bigint id PK
        varchar name UK
        int alert_lead_months
    }
    COMPONENTS {
        bigint id PK
        bigint system_id FK
        varchar name
        varchar product_slug
        varchar release_cycle
        varchar installed_version
        date manual_deadline
        varchar manual_source
        date manual_checked_at
    }
    COMPONENT_DEPENDENCIES {
        bigint system_id FK
        bigint component_id PK,FK
        bigint depends_on_component_id PK,FK
    }
    SYSTEM_DEPENDENCIES {
        bigint system_id PK,FK
        bigint depends_on_system_id PK,FK
    }
    LIFECYCLE_API_CACHE {
        varchar product_slug PK
        jsonb response_body
        timestamptz fetched_at
    }
    RESPONSE_PLANS {
        bigint id PK
        bigint component_id UK,FK
    }
    PLANNED_WORK_ITEMS {
        bigint id PK
        bigint plan_id FK
        varchar name
        date start_date
        date end_date
        varchar status
        varchar downtime_status
        date completed_at
    }
    PLAN_CHECK_ITEMS {
        bigint plan_id PK,FK
        varchar item_code PK
        boolean completed
    }
```

`LIFECYCLE_API_CACHE`は最後に正常取得した製品ごとのAPI応答を保存する。キャッシュがまだない製品も構成要素に紐づけられるよう、`product_slug` はキャッシュ表への外部キーにせず、同じslugをキーにアプリケーション層で対応づける。構成要素の `release_cycle` で対象サイクルを識別する。依存関係は「AがBに依存する」とき、`component_id`／`system_id` にA、`depends_on_*_id` にBを保存する。構成要素間依存には `system_id` を持たせ、複合外部キーでAとBが同一システムに属することを保証する。

画面では1システム配下の複数構成要素を同じ画面に並べて表示する。データは構成要素単位で管理し、各構成要素に導入済みバージョンと0または1件の対応計画を保持する。システム全体で対応計画を1件だけ共有する設計ではない。

## 3. テーブル案

| テーブル | 主な列・制約 | 用途 |
|---|---|---|
| `systems` | `id` PK、`name` VARCHAR(200) NOT NULL UNIQUE、`alert_lead_months` NOT NULL DEFAULT 12かつ0以上 | システムと未計画警告期間 |
| `components` | `id` PK、`system_id` FK、`name` VARCHAR(200)、任意の `product_slug` と `release_cycle`、任意の導入済みバージョン、手入力期限・出典・確認日、`memo` VARCHAR(2000) NOT NULL DEFAULT ''。`UNIQUE(system_id, name)`、製品とサイクルは両方NULLまたは両方設定 | システムに属する構成要素とライフサイクル対応づけ、自由記述メモ |
| `component_dependencies` | `(component_id, depends_on_component_id)` 複合PK、`system_id` を含む複合FKで同一システムを保証、自己依存禁止 | 同一システム内の構成要素依存 |
| `system_dependencies` | `(system_id, depends_on_system_id)` 複合PK、自己依存禁止 | システム間依存 |
| `lifecycle_api_cache` | `product_slug` PK、`response_body` JSONB、`fetched_at` TIMESTAMPTZ | 最後に正常取得した製品API応答。失敗時に上書きしない |
| `response_plans` | `id` PK、`component_id` UNIQUE FK | 構成要素の対応計画。期限は構成要素のライフサイクル情報から導出 |
| `planned_work_items` | `id` PK、`plan_id` FK、`name` VARCHAR(200)、`start_date`、`end_date`、`status`（TENTATIVE／CONFIRMED／POSTPONED／CANCELLED／COMPLETED）、`downtime_status`（UNCONFIRMED／YES／NO）、完了時のみ `completed_at` | 1つの対応計画に属する複数の単日・期間作業予定、状態、停止予定、担当者が入力した完了日 |
| `plan_check_items` | `(plan_id, item_code)` 複合PK、`completed` NOT NULL DEFAULT FALSE、コードを固定4種類に制限 | 対応計画チェックリスト（短い表示では「計画チェックリスト」）の項目状態 |

## 4. 期限・状態の導出案

- 対応期限は、紐づくAPIサイクルのEOL日、なければサポート終了日を使い、どちらもなければ手入力期限を使う。API対応づけがない場合も手入力期限を使う。
- 作業予定がない場合は「未計画」、仮予定があれば「計画中」、確定済み未完了の予定が1つでもあれば「対応中」、すべての予定が完了入力済みなら「完了」とする。
- 作業予定の確定と完了は担当者の操作で記録する。完了時は実際の完了日を記録し、予定日を過ぎただけでは完了扱いにしない。
- 延期・中止は状況集計から除外する。有効な予定がなければ「未計画」、有効な予定がすべて完了なら「完了」とする。
- 未計画アラートは対応計画の有無ではなく、有効な作業予定がないかどうかで判定する。延期・中止のみの場合も未計画とする。
- 期限・計画状況や年度別一覧はアプリケーション層で導出し、DBに重複した状態値を持たせない。

## 5. 制約案

- システム名は全体で一意、構成要素名は同一システム内で一意。
- 1構成要素は1システムに所属し、API製品・サイクルは0または1組。
- 構成要素間依存は同一システム内に限定する。複合外部キーでDB側も保証する。
- 自己依存は登録不可。循環依存は要件上許容し、影響探索側で訪問済み集合を使って停止させる。
- 依存関係、構成要素、計画が残るレコードの削除を防ぐ。FKは原則 `ON DELETE RESTRICT`。
- 警告期間は0以上の月数とする案。
- 対応計画作成時は、アプリケーション層で対応計画チェックリストの4項目を同一トランザクション内に作成する。DBは項目コードを4種類に制限するが、各計画に4件が必ず存在することはトランザクション処理で保証する。

## 6. 確認済み事項

1. 構成要素には、APIのリリースサイクルとは別に導入済みバージョンを保存する。
2. 対応計画は構成要素ごとに0または1件とする。履歴や複数計画は任意機能の範囲で扱う。
3. 1システムの画面に複数構成要素を並べて表示するが、導入済みバージョン・ライフサイクル情報・対応計画・対応計画チェックリストは構成要素ごとに扱う。
4. 対応計画の下に複数の作業予定を置き、日付は単日または開始日から終了日までの期間で表す。停止予定は「未確認／あり／なし」で保持する。

## 7. 初回スキーマの検証結果

- Flyway V1で全7テーブルを作成し、V2でAPIキャッシュがまだない製品も構成要素に紐づけられるよう制約を調整する。カスケード削除は使わず、参照中データの削除を制限する。
- PostgreSQL 18に対する実適用と、制約を含むSQL検証の結果は[決定事項.md](./決定事項.md)の2026/12/03作業実績に記録する。

## 8. Issue #2の追加変更

- V3で `components.memo VARCHAR(2000) NOT NULL DEFAULT ''` を追加する。既存データは空文字で移行し、V1・V2は変更しない。
- `component_dependencies` と `system_dependencies` はV1作成済みのテーブルを使用する。依存方向はAがBに依存するとき、Aを依存元、Bを依存先として登録する。
- 構成要素間依存は既存の複合外部キーで同一システム内に制限する。両テーブルの複合主キーで重複を防ぎ、自己依存はDB制約とアプリケーション検証の両方で拒否する。

## 9. Issue #3の追加変更

- V4で `response_plans.planned_date` を廃止し、`planned_work_items` を追加した。予定期間は `start_date <= end_date`、状態と停止予定は固定コードに制限する。
- 「延期」「中止」の追加に合わせ、確定フラグではなく単一の `status` 列で状態を管理する。`completed_at` は完了状態の場合にのみ必須とする。
- 対応計画作成時はチェック4件を同一トランザクションで作成する。作業予定のある計画は削除を拒否し、先に作業予定を整理する。
