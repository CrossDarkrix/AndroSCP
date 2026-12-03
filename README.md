# AndroSCP

Android 向けの WinSCP 風ファイルマネージャです。
FTP / FTPS / SFTP / WebDAV に対応した、2ペイン＋タブ式のファイル転送アプリです。

A WinSCP-style file manager for Android.
A dual-pane, tabbed file transfer app for FTP / FTPS / SFTP / WebDAV.

## 特徴 / Features

- 2ペインブラウザ＋接続タブ（複数の接続先を同時に開いて切り替え）
- 戻る / 進む履歴、完全なパスを表示するアドレスバー（タップで直接入力も可能）
- ツリー表示（シンボリックリンク対応、今いるフォルダまで自動で展開）
- 画像サムネイル（メモリ＋ディスクの2層キャッシュ）
- 複数選択で一括ダウンロード / アップロード、フォルダの再帰転送
- 長押しメニュー：開く / 編集 / 別のアプリで開く / 名前変更 / 削除 / 詳細
- コードエディタ内蔵（シンタックスハイライト、Markdown / HTML プレビュー、ドキュメントタブ）
- SSH ターミナル（SFTP 接続時、Termux 風の追加キー列・コマンド履歴つき）
- ファイル種別アイコン（画像 / 動画 / 音楽 / 圧縮 / PDF / APK / テキスト / コード等、手描きアイコン）
- 隠しファイル（ドットで始まる名前）は既定で非表示（設定で表示可）
- テーマ5種：フラット / すりガラス風 / マテリアル / Windows 風 / Mac 風
- 日本語 / English の表示切替
- 接続が切れた時は自動で再接続、開いていたフォルダが消えていたら一番上に戻って再読み込み
- 診断ログ（異常終了の次回起動で全画面表示、コピーして共有可能）

- Dual-pane browser with connection tabs (open several sessions at once)
- Back / forward history and a full-path address bar (tap to type a path)
- Tree view (symlink-aware, auto-expands to the current folder)
- Image thumbnails with a two-level (memory + disk) cache
- Multi-select batch download / upload, recursive folder transfers
- Long-press menu: Open / Edit / Open with… / Rename / Delete / Details
- Built-in code editor (syntax highlighting, Markdown / HTML preview, document tabs)
- SSH terminal for SFTP sessions, Termux-style extra keys and command history
- Hand-drawn file-type icons (image / video / audio / archive / PDF / APK / text / code and more)
- Hidden files (dot-prefixed names) are not listed by default (can be shown in settings)
- Five themes: Flat / Frosted Glass / Material / Windows / Mac
- Japanese / English UI
- Automatic reconnect when a connection drops; if the open folder was deleted, falls back to the top level and reloads
- Diagnostics log (shown full-screen after an abnormal exit, copyable for sharing)

## 動作環境 / Requirements

- Android 10 (API 29) 以上 / Android 10 (API 29) or later

## ビルド / Build

JDK 17 + Gradle 8.9（AGP 8.5.2 / Kotlin 2.0.20）

```
gradle assembleRelease
```

署名用の `keystore.properties` がプロジェクト直下に無い場合は、デバッグ署名でビルドされます。
Without a `keystore.properties` in the project root, the release build falls back to the debug signing key.

## 依存ライブラリ / Libraries

- Apache Commons Net (FTP / FTPS)
- JSch (mwiede fork) (SFTP / SSH)
- OkHttp (WebDAV)
