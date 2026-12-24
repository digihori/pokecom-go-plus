## SHARP Web engine — s3-bin-1

現行の Web 用ビルドはリポジトリ直下で JDK 21、Node.js、wasm32 SIMD 対応の clang を用い、以下を実行する。初回は依存取得のため必要に応じて --offline を外す。

```sh
sh core/web-s1/verify.sh --offline
sh core/web-s1/direct.sh --offline
```

配布対象は core/web-s1/build/sharp-direct/ の manifest.json と記載された3ファイル。作業ツリーがクリーンなコミットで生成し、sourceCommit と dirty=false を確認する。外部リポジトリや実録音はビルドに不要。manifest の verification は同梱の合成試験を指す。非公開録音による照合は共通 Web で別途実施する。

API 0.1。BASIC 14機種、S1 BIN 10機種、PC-1245 OLD BIN の双方向変換。OLD BIN はテープ名が英大文字・数字で最大7文字、無名可。入力は 8 / 16 bit 整数 PCM のモノラル・ステレオ。出力は 8 kHz、8 bit、モノラル。S1 BIN は 44.1 / 48 kHz、16 bit、明示チャンネルで直接復調する。Wasm 非対応時は共通 Worker で従来経路を選択する。

以下は開発時点の記録。

# SHARP BIN 往復検証の引き継ぎ

**最新**　[工程 S3 の対応表・統合用 JS・再現手順](S3.md)。現在の verify.sh は S1〜S3 を実行する。

**追記**　[工程 S2 の実装と試験記録](S2.md)。以下のハッシュは S1 当時のもの。

日付・担当・完了工程・次工程 = 2026-12-22 SHARP。工程 S1 合格。次は工程 S2 の逐次復元。

リポジトリ・ブランチ・基準SHA・成果SHA・未コミット差分 = pokecom-go-plus main 2d293ee1624f94a5b4d4701d39cb418cd65afb34。設計基準 b1abe5c と wav ソースは同一。開始時 clean。成果は dirty（core/web-s1 と PORTING_NOTES.md）、成果SHAなし。

契約版・エンジン版・対応機種と形式 = v0.1 案参照、試作 s1-probe-1。信号形式 S1 BIN 双方向のみ。機種認定、Worker API、実行番地は対象外。

成果物とmanifestの場所・SHA-256 = core/web-s1/build/js/packages/sharp-s1/kotlin/ 内の読み込み順。開発用のみ。配布用 manifest は S3 で作成予定。

- kotlin-kotlin-stdlib.js 7552dc4461b434d572709b2effa9cf223ea0bd2776c5d5b40a306a2b982a7932
- sharp-s1.js d6b952634bb50e906fa0c4fd3ea184a141d07ad1817c896efd0cfd95a722bd90
- 比較出力 build/jvm.txt と build/node.txt はともに 38bed378f8bd87fce7c4c9e7625fc56bfc83048ff13934776d968b0435af1d09

ビルド環境・再現コマンド = JDK 21.0.11、Gradle Wrapper 8.14.4、Node.js 26.5.1。JS 標準ライブラリのローカルキャッシュに合わせ独立ビルドのみ Kotlin 2.4.21。本体は 2.4.20。リポジトリ直下で実行。初回の依存取得時は --offline を外す。CHROME 未指定時はブラウザ試験を省略。

```sh
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
CHROME="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" sh core/web-s1/verify.sh --offline
./gradlew --gradle-user-home .gradle-local --offline :core:desktopTest build
```

試験入力・期待値・実測値・未実施項目 = Probe.kt が (73 × i + 128) mod 256 を生成。1、119、120、121、240 バイトは S1TEST、開始 0x8123。256 バイトは BINTEST → BINTES（既存の6文字制限）、0xFF00〜0xFFFF。終了は開始＋長さ−1。全6件で各環境が全バイト、名前、両番地を検証し、フレーム数を含む出力も3環境で一致。既存テストと build 成功。Android Lint で Kotlin メタデータ 2.4.0 と期待版 2.2.0 の不一致出力あり。

端末・ブラウザ・録音長・処理時間・ピークメモリ = macOS 27.2.1 arm64、Chrome 159.0.8154.113 headless。合成 8 kHz 8 bit モノラル 4.832〜13.056 秒。時間・メモリ未計測。

既知の制約・契約変更案・他担当への依頼 = WAV 全量処理。長時間、分割、破損、64 KiB、実録音、実機、スマホ、BASIC は未検証。契約変更なし。統合時に名前の正規化を利用者に示すことを推奨。公開不可。
