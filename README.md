<div align="center">

<img src="docs/assets/logo.svg" width="84" alt="Android Phone Bridge のロゴ" />

# Android Phone Bridge 日本語版

**AIエージェントに、Androidスマホの画面を見せて操作させるためのアプリと中継サーバー。root不要。**

**日本語** | [English](README.en.md) | [简体中文](README.zh-CN.md)

</div>

> [!NOTE]
> [hsd221/android-phone-bridge](https://github.com/hsd221/android-phone-bridge) v0.4.1 をもとにした非公式のフォークです。
> 日本語化と画面の作り直しが中心で、中継サーバーは元のままです。元の説明は [README.en.md](README.en.md) にあります。

## できること

- 許可したアプリの画面を読む、撮影する
- アプリを開く、タップ、スワイプ、文字入力、戻る
- 画面のロックと解除（PINはスマホの中だけに暗号化して保存）
- 通知、クリップボード、写真、位置情報、ファイルの利用（必要なものだけオン）

最初はすべて拒否の状態です。使わせるアプリと機能を、スマホ側で1つずつ許可します。

## 画面

<table align="center">
  <tr>
    <td align="center"><img src="docs/assets/ui-ja-apps.png" width="180" alt="使わせるアプリの一覧" /><br /><sub><b>使わせるアプリ</b><br />許可中のものが上に並ぶ</sub></td>
    <td align="center"><img src="docs/assets/ui-ja-tools.png" width="180" alt="機能のスイッチ" /><br /><sub><b>できること</b><br />オン・オフを文字でも表示</sub></td>
    <td align="center"><img src="docs/assets/ui-ja-pin-typing.png" width="180" alt="PINの入力中" /><br /><sub><b>PINの入力中</b><br />桁数と未保存を表示</sub></td>
    <td align="center"><img src="docs/assets/ui-ja-pin-saved.png" width="180" alt="PINの保存後" /><br /><sub><b>PINの保存後</b><br />登録済みかひと目でわかる</sub></td>
  </tr>
</table>

## 元の版との違い

**表示と操作**

- 日本語表示を追加
- ホーム、許可、設定の3画面を作り直し、いまの状態と「すべて止める」をホームに配置
- スイッチのオン・オフを、色だけでなく形と文字でも表示
- PINの入力中・保存済みの状態を表示
- 全アプリや全機能の一括許可と、PINの削除に確認画面を追加
- QR読み取り画面で、カメラの映像が横倒しになる問題を修正
- 線の太さが不ぞろいなQRコードや、白黒が反転したQRコードも読み取れるように改善

**許可の判定（安全性に関わる変更）**

- 元の版は、許可していないアプリの窓が1つでも見えていると操作を拒否します。この版では、システムの細いステータスバーと、画面下端の細いナビゲーションバー、カメラ穴の位置にある小さな窓だけを例外にしました。
- カメラ穴の窓は、横画面にすると画面の端へ移ります。元の版ではこれが原因で、横画面の操作がすべて拒否される機種があります。例外にするのは、実際のカメラ穴の範囲に収まっている場合だけです。
- ステータスバー上へのタップやスワイプは拒否します。開いた通知一覧とクイック設定は例外に含めていません。
- 「ロック解除を許可」のスイッチ1つで、遠隔解除の許可と `phone_unlock` 機能を同時に切り替えます。元の版では別々の設定です。

## 仕組み

```mermaid
flowchart LR
    Agent["AIエージェント"] -- "MCP" --> Bridge["中継サーバー (Node.js 22+)"]
    Phone["スマホのアプリ"] -- "スマホ側から接続" --> Bridge
```

スマホから中継サーバーへ接続するので、スマホ側のポートを開ける必要はありません。

## 使い方

必要なもの: Android 11以上のスマホ、中継サーバーを動かすPCかサーバー、アプリをビルドするためのJDK 17とAndroid SDK 36。

### 1. 中継サーバーを動かす

Node.js 22以上で、このリポジトリのフォルダーから実行します。`<PCのアドレス>` は、スマホから届くアドレスに置き換えてください。

```sh
npm ci
npm run build
node dist/cli.js init --config bridge.config.json --public-url http://<PCのアドレス>:8787 --host 0.0.0.0 --allow-insecure-lan
node dist/cli.js serve --config bridge.config.json
```

> [!WARNING]
> この例は暗号化しないHTTPです。自宅のLANやVPNなど、信頼できるネットワークの中だけで使ってください。インターネットに公開する場合はHTTPSにします。

HTTPSやDockerでの動かし方は[導入ガイド（英語）](docs/DEPLOYMENT-EN.md)にあります。

### 2. アプリを入れる

この日本語版の完成済みAPKは配布していません。自分でビルドします。

```sh
cd android
./gradlew :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

> [!IMPORTANT]
> 公式版とは署名が違うため、公式版への上書きはできません。先に公式版を削除してください（設定とペアリングも消えます）。アプリ内の「更新を確認」で見つかる公式版も、この版には上書きできません。

### 3. スマホとつなぐ

1. サーバー側の別の画面で、コードを表示します。コードは1回だけ使え、5分で切れます。

   ```sh
   node dist/cli.js pair --config bridge.config.json
   ```

2. アプリの「ホーム」で、アドレスとコードを入力します。HTTPでつなぐときは、HTTP接続を許可するスイッチもオンにします。
3. 「ホーム」の「いまの状態」で、「要設定」になっている項目を設定します。
4. 「許可」で、使わせるアプリとできることを選びます。

ユーザー補助が灰色で選べないときは、システムの「アプリ情報」→ 右上のメニュー →「制限付き設定を許可」を先に押してください。

### 4. AIエージェントとつなぐ

`bridge.config.json` の `harnessToken` を使って、MCPクライアントに登録します。このキーを持つ相手は、許可した範囲でスマホを操作できます。公開しないでください。

```json
{
  "mcpServers": {
    "phone": {
      "url": "http://<PCのアドレス>:8787/mcp",
      "headers": { "Authorization": "Bearer <harnessToken>" }
    }
  }
}
```

全23個のツールは [README.en.md](README.en.md#mcp-tools)、詳しい仕様は[プロトコル（英語）](docs/PROTOCOL-EN.md)にあります。

## わかっている問題

- ターミナルの文字幅や行間によっては、ペアリング用のQRコードの形が崩れて読み取れません。そのときは手で入力してください。
- 実機で確認したのは、SHARP A003SH（Android 12）とmoto g64y 5G（Android 15）だけです。明るい配色は、見た目を細かく点検していません。
- メモリの少ないスマホで重いゲームを動かすと、Androidがこのアプリを終了させ、接続が切れることがあります。
- `androidTest` の画面操作テストは、新しい画面に合わせて直していません。
- 中国語表示では、作り直した画面の一部が英語になります。

## ライセンス

[Apache License 2.0](LICENSE)。元の作者は [hsd221](https://github.com/hsd221) さんです。

この版についての問題は、元の作者に問い合わせないでください。
