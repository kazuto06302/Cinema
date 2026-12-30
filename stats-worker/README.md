# cinema-stats

Cinemaの利用データを受け取って貯めるサーバーです(Cloudflare Workers + D1)。Mod本体のビルドには関係しません。

## 貯めるもの

| 項目 | 中身 | どこで決まるか |
|---|---|---|
| `uuid` | MinecraftアカウントのUUID | Modが送る |
| `mod_version` | Cinemaのバージョン | Modが送る |
| `country` | 2文字の国コード | Cloudflareが接続元から判定 |
| `minute` | 起動した時刻(分単位。1970年からの分数、UTC) | サーバーの時計 |

IPアドレスは保存しません。365日より古い記録は、毎日自動で消えます。

## 公開の手順

Node.jsとCloudflareのアカウントが要ります。このフォルダで、順番に実行します。

```sh
npm install
npx wrangler login
npx wrangler d1 create cinema-stats
```

出てきた `database_id` を `wrangler.jsonc` に書きます(設定を自動で足すか聞かれたら、足さずに手で書き換えます)。

```sh
npx wrangler d1 execute cinema-stats --remote --file=./schema.sql
npx wrangler secret put STATS_KEY
npx wrangler deploy
```

`STATS_KEY` は、集計を見るときの合言葉です。推測されにくい長い文字列にして、リポジトリには書かないでください。

最後に、表示されたURL(`https://cinema-stats.〇〇.workers.dev`)に `/v1/launch` を付けて、Modの `CinemaLinks.STATS` に入れます。**空の間、Modは何も送らず、お知らせも出しません。**

## 集計を見る

`https://cinema-stats.〇〇.workers.dev/` を開いて、`STATS_KEY` を入れます。

新しい200件の一覧と、日ごと・バージョン・国・時間帯の集計が出ます。

それより前も1件ずつ見るとき(日本時間。`LIMIT` を増やします):

```sh
npx wrangler d1 execute cinema-stats --remote --command "SELECT datetime(minute * 60, 'unixepoch', '+9 hours') AS time, uuid, mod_version, country FROM launches ORDER BY minute DESC LIMIT 50"
```

頼まれて、特定の人の記録を消すとき:

```sh
npx wrangler d1 execute cinema-stats --remote --command "DELETE FROM launches WHERE uuid = '〇〇'"
```
