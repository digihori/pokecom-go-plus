# Pokecom SC61 Studio 1.2.5

## 日本語

- **マシン語の読み込みでIntel HEXに対応しました。** Studioでの直接ロード、プロジェクトのビルド、WAVツールで同じ判別方法を使います。
- `.hex` はファイルの内容からIntel HEXとアドレス付き16進ダンプを自動判別します。従来のアドレス付きダンプも、拡張子を変えずに読み込めます。
- `.dmp` は従来どおりアドレス付きダンプ専用、`.ihx` はIntel HEX専用です。アドレスのない16進数列は読み込めません。

## English

- **Studio now loads Intel HEX machine code.** Direct loading, project builds, and the WAV Tool use the same format detection rules.
- For `.hex` files, Studio detects Intel HEX or an address-prefixed hex dump from the file contents. Existing dumps with a `.hex` extension work without renaming.
- Use `.dmp` for address-prefixed dumps only and `.ihx` for Intel HEX only. Hexadecimal byte sequences without addresses are not supported.
