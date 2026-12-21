package com.digihori.pgp.player

/** Player interface copy. Machine key legends and LCD indicators follow the hardware. */
public class PlayerStrings(public val japanese: Boolean) {
    public fun controllerButton(name: String, label: String): String = if (japanese) label else when (name) {
        "SOUTH" -> "A / Down"
        "EAST" -> "B / Right"
        "WEST" -> "X / Left"
        "NORTH" -> "Y / Up"
        else -> label
    }

    public fun document(stem: String): String = stem + if (japanese) ".md" else ".en.md"

    private fun text(ja: String, en: String): String = if (japanese) ja else en

    public val settingsSaved: String = text("設定を保存しました", "Settings saved")
    public val saving: String = text("保存しています…", "Saving…")
    public val destinationError: String = text("保存先を開けませんでした", "Could not open the destination.")
    public val saveComplete: String = text("保存完了", "Save complete")
    public val saveFailed: String = text("保存できませんでした", "Save failed")
    public val chooseFile: String = text("ファイルを選択してください", "Choose a file.")
    public val selectionFailed: String = text("選択できませんでした", "Could not select the file.")
    public val loading: String = text("読み込んでいます…", "Loading…")
    public val fileNameError: String = text("ファイル名を取得できませんでした", "Could not read the file name.")
    public val chooseProgram: String = text("bas／dmp／hex／ihxファイルを選択してください", "Choose a .bas, .dmp, .hex or .ihx file.")
    public val openFileError: String = text("ファイルを開けませんでした", "Could not open the file.")
    public val loadFailed: String = text("ロードできませんでした", "Load failed")
    public val modelChanged: String = text(
        "機種またはSessionが変更されました。再選択してください。",
        "The model or session changed. Select the file again.",
    )
    public val loadComplete: String = text("ロード完了", "Load complete")
    public val sessionChanged: String = text("Sessionが変更されました。", "The session changed.")
    public val chooseDestination: String = text("保存先を選択してください", "Choose a save location.")
    public val tooLarge: String = text("ファイルが大きすぎます（上限2 MiB）", "The file is larger than 2 MiB.")

    public val checkingRom: String = text("ROMを検証しています…", "Checking ROM…")
    public val wrongRom: String = text("選択したROMの機種は現在のPlayer対象と一致しません。", "This ROM is for a different model.")
    public val checkingInstallation: String = text("登録状況を確認しています…", "Checking installed ROMs…")
    public val loadingRoms: String = text("ROM一覧を読み込んでいます…", "Loading ROM list…")
    public val chooseRom: String = text("ROMファイルを選択してください", "Choose a ROM file.")
    public val pickerError: String = text("ファイル選択を開けませんでした。", "Could not open the file picker.")
    public val savingRom: String = text("ROMを保存しています…", "Saving ROM…")
    public val sessionError: String = text("Sessionを生成できませんでした", "Could not create a session.")
    public val loadingRom: String = text("ROMを読み込んでいます…", "Loading ROM…")
    public val restartRam: String = text("RAM制限解除の設定を適用して起動し直します。", "Restart to apply the RAM setting.")
    public val deletingRom: String = text("ROMを削除しています…", "Deleting ROM…")
    public val restoringRom: String = text("ROMを復元しています…", "Restoring ROM…")
    public val unavailableModel: String = text("この機種は現在のPlayerでは選択できません", "This model is unavailable in Player.")
    public val romMissing: String = text("保存済みROMが見つかりません", "No saved ROM found.")
    public val romInvalid: String = text("保存済みROMの検証に失敗しました", "The saved ROM failed validation.")
    public val romError: String = text("ROM操作に失敗しました。", "ROM operation failed.")

    public val titleHint: String = text(
        "液晶をタップ、または画面上部から下にスワイプでタイトルバーを表示",
        "Tap the LCD or swipe down from near the top to show the title bar.",
    )
    public val back: String = text("戻る", "Back")
    public val sharedMappings: String = text(
        "割当は全機種で共通です。この機種にないキーの割当は保持されますが、入力されません。",
        "Assignments apply to all models. Keys missing on this model keep their assignments but send no input.",
    )
    public val runAction: String = text("実行", "Run")
    public val pauseAction: String = text("一時停止", "Pause")
    public val resetAction: String = text("リセット", "Reset")
    public fun cpuState(state: String): String = if (!japanese) state else when (state) {
        "RUNNING" -> "実行中"
        "PAUSED" -> "一時停止中"
        "FAULTED" -> "エラー停止"
        else -> state
    }

    public val cpuRunning: String = text("CPU実行中、タップで一時停止", "CPU running. Tap to pause.")
    public val cpuPaused: String = text("CPU停止中、タップで再開", "CPU paused. Tap to resume.")
    public val cpuFault: String = text(
        "CPUエラー停止、メニューからリセットしてください",
        "CPU stopped due to an error. Choose Reset from the menu.",
    )
    public val settings: String = text("設定", "Settings")
    public val help: String = text("ヘルプ・情報", "Help & information")
    public val controls: String = text("エミュレータ操作", "Emulator controls")
    public val programs: String = text("プログラム", "Programs")
    public val mode: String = text("動作モード", "Operating mode")
    public val display: String = text("表示", "Display")
    public val home: String = text("ホームへ戻る", "Back to home")
    public val backLink: String = text("‹ 戻る", "‹ Back")

    public val manageRoms: String = text("ROM管理", "Manage ROMs")
    public val cpuSpeed: String = text("CPU速度", "CPU speed")
    public val sound: String = text("サウンド", "Sound")
    public val controllerSettings: String = text("コントローラ設定", "Controller settings")
    public val load: String = text("ロード", "Load")
    public val saveBasic: String = text("BASICを保存", "Save BASIC")
    public val saveMachineCode: String = text("マシン語を保存", "Save machine code")
    public val aboutPlayer: String = text("Playerとは", "About Player")
    public val aboutStudio: String = text("Studioについて", "About Studio")
    public val privacy: String = text("プライバシーポリシー", "Privacy policy")
    public val licenses: String = text("バージョン・ライセンス", "Version & licenses")
    public val fullScreen: String = text("全画面表示", "Full screen")
    public val trial: String = text("PC-1245 体験モード", "PC-1245 demo")

    public val tiles: String = text("タイル", "Tiles")
    public val listLayout: String = text("リスト", "List")
    public val chooseModel: String = text("機種を選択", "Choose a model")
    public val restoreError: String = text(
        "選択中のROMを復元できませんでした。ROM管理で確認するか、別の機種を選択してください。",
        "Could not restore the selected ROM. Check Manage ROMs or choose another model.",
    )
    public val resumeHelp: String = text(
        "Playerとホームを同じ機種で往復する場合はRAMを維持します。実行中なら自動再開し、明示停止は維持します。",
        "Returning to the same model keeps RAM intact. A running CPU resumes and a paused CPU stays paused.",
    )
    public val switchHelp: String = text(
        "別の機種へ切り替える場合は、確認後に起動し直します。RAMとロード済みプログラムは引き継ぎません。",
        "Switching models restarts the emulator after confirmation. RAM and loaded programs will be lost.",
    )
    public val unlockRam: String = text("RAM制限解除", "Unlock RAM")
    public val checking: String = text("ROMを確認しています…", "Checking ROM…")
    public val installed: String = text("登録済み", "Installed")
    public val notInstalled: String = text("ROM未登録", "No ROM")
    public val tryDemo: String = text("ROMなしで試す", "Try without a ROM")
    public val play: String = text("プレイ", "Play")
    public val installRom: String = text("ROMを登録", "Install ROM")

    public val romStorage: String = text(
        "シリーズごとにROMを1セット保存します。切替・置換時にRAMは引き継ぎません。",
        "Player stores one ROM set per series. Switching or replacing ROMs clears RAM.",
    )
    public val inUse: String = text("（使用中）", " (in use)")
    public val unregistered: String = text("未登録", "Not installed")
    public val replaceRom: String = text("置換", "Replace")
    public val importRom: String = text("取込み", "Import")
    public val useRom: String = text("使用する", "Use")
    public val deleteRom: String = text("削除", "Delete")
    public val cancel: String = text("キャンセル", "Cancel")
    public val proceed: String = text("実行", "Continue")
    public val romList: String = text("ROM一覧へ", "ROM list")
    public val closeButton: String = text("閉じる", "Close")
    public val linkError: String = text(
        "外部リンクを開けませんでした。ブラウザの設定を確認してください。",
        "Could not open the link. Check your browser settings.",
    )
    public val documentError: String = text("同梱文書を読み込めませんでした。", "Could not open the bundled document.")
    public val version: String = text("バージョン", "Version")
    public val technicalPreview: String = text("\nTechnical Preview（早期評価版）", "\nTechnical preview")
    public val licenseHelp: String = text(
        "アプリ本体はMIT Licenseです。ROMは含まれていません。第三者ソフトウェアの通知とライセンスは同梱文書を参照してください。",
        "The app uses the MIT License. ROMs are not included. See the bundled notices and licenses for third-party software.",
    )
    public val notices: String = text("第三者ソフトウェアの通知", "Third-party notices")
    public val downloadStudio: String = text("Studioの配布ページ（外部）", "Download Studio (external)")
    public val projectPage: String = text("プロジェクト・使い方（外部）", "Project and documentation (external)")

    public val playSounds: String = text("ポケコンの音を再生", "Play device sounds")
    public val soundHelp: String = text(
        "全機種共通です。音量は端末のメディア音量で調整してください。ホーム・停止中・背景では再生しません。",
        "Applies to all models. Use the device media volume. Sound stops on Home, while paused and in the background.",
    )
    public val audioRetryHelp: String = text(
        "他のアプリによる音声の使用やヘッドホンの切断で停止した場合は、CPUの再開またはOFF→ONで再試行できます。",
        "If another app interrupts audio or headphones disconnect, resume the CPU or turn sound off and on to retry.",
    )
    public val speedHelp: String = text(
        "全機種共通です。各機種の標準速度に対する倍率です。音の高さとテンポも変わります。",
        "Applies to all models. Speed is relative to each model’s standard speed. Pitch and tempo change with CPU speed.",
    )
    public val setupHelp: String = text(
        "ROMは同梱していません。準備・登録の手順はこちら。",
        "ROMs are not included. Learn how to prepare and install one.",
    )
    public val setupGuide: String = text("はじめに・ROMの準備方法（外部）", "ROM setup guide (external)")

    public val saveBasicFile: String = text("BASICをセーブ", "Save BASIC")
    public val saveBasicHelp: String = text("現在のBASICプログラムをファイルに保存します。", "Save the current BASIC program to a file.")
    public val saveToFile: String = text("ファイルへセーブ", "Save to file")
    public val startAddress: String = text("開始", "Start")
    public val endAddress: String = text("終了", "End")
    public val addressRange: String = text("0000〜FFFF・開始≦終了", "0000–FFFF, start ≤ end")
    public val backspace: String = text("1文字削除", "Backspace")
    public val clearInput: String = text("クリア", "Clear")
    public val save: String = text("保存", "Save")

    public val pauseFirst: String = text("実行を停止してから操作してください。", "Pause the CPU first.")
    public val reselectModel: String = text("選択時と現在の機種が異なります。再選択してください。", "The model changed. Select the file again.")
    public val invalidUtf8: String = text("UTF-8テキストとして読み込めません。", "Cannot read the file as UTF-8.")
    public val noData: String = text("ダンプにデータがありません。", "The dump contains no data.")
    public val rangeError: String = text("保存するアドレス範囲が不正です。", "Invalid save range.")
    public val unsupportedBasic: String = text("この機種のBASIC変換は未対応です。", "This model does not support BASIC conversion.")
    public val initializeBasic: String = text(
        "BASIC領域が初期化されていません。ROMを実行して初期化してから再試行してください。",
        "BASIC memory is uninitialized. Run the ROM to initialize it and try again.",
    )
    public val unsupportedSave: String = text("この機種のBASIC保存は未対応です。", "Saving BASIC is unavailable for this model.")
    public val basicConversion: String = text("BASICをテキストへ変換できませんでした。", "Could not convert BASIC to text.")

    public val audioFailed: String = text(
        "音声を出力できません。サウンドをOFF→ONにするか、CPUを再開すると再試行します。",
        "Audio output failed. Resume the CPU or turn sound off and on to retry.",
    )
    public val audioInterrupted: String = text(
        "他のアプリへ音声出力を譲りました。CPUの再開またはサウンドOFF→ONで再試行できます。",
        "Another app took over audio. Resume the CPU or turn sound off and on to retry.",
    )
    public val disconnectedOutput: String = text(
        "音声出力先が切断されました。CPUの再開またはサウンドOFF→ONで再試行できます。",
        "Audio output disconnected. Resume the CPU or turn sound off and on to retry.",
    )
    public val audioFocus: String = text(
        "音声フォーカスを取得できません。CPUの再開またはサウンドOFF→ONで再試行できます。",
        "Audio focus unavailable. Resume the CPU or turn sound off and on to retry.",
    )
    public val audioRetry: String = text(
        "音声出力に失敗しました。CPUの実行またはサウンドONで再試行できます。",
        "Audio output failed. Choose Run or turn sound on to retry.",
    )
    public val interrupted: String = text("音声割込み中", "Audio interrupted")
    public val audioPaused: String = text("音声停止中。CPUの実行またはサウンドONで再試行できます。", "Audio paused. Choose Run or turn sound on to retry.")
    public val outputChanged: String = text(
        "出力先が変更・切断されました。CPUの実行またはサウンドONで再試行できます。",
        "Audio output changed or disconnected. Choose Run or turn sound on to retry.",
    )

    public val menu: String = text("メニュー", "Menu")
    public val enlarge: String = text("液晶を拡大", "Enlarge display")
    public val enableController: String = text("コントローラを有効", "Enable controller")
    public val controllerHelp: String = text(
        "設定は全体で1セットです。変更時に自動保存します。",
        "Settings apply to all models and are saved automatically.",
    )
    public val noController: String = text("コントローラ未接続。割当は編集できます。", "No controller connected. You can still edit assignments.")
    public val chooseController: String = text("使用するコントローラ", "Controller")
    public val selectDevice: String = text("選択してください", "Choose a controller")
    public val unsupportedController: String = text(
        "extendedGamepad非対応のため入力を利用できません。",
        "This controller does not support extendedGamepad input.",
    )
    public val unavailable: String = text("利用不可", "Unavailable")
    public val sticksHelp: String = text(
        "左スティックは十字キーと同じ割当を使います。右スティックの4方向（R↑など）は個別に割り当てられます。設定中は点灯を確認できます。",
        "The left stick uses the D-pad assignments. Assign each right stick direction separately. Press a button to test it here.",
    )
    public val keyboardConnected: String = text("Physicalキーボード接続中", "Hardware keyboard connected")
    public val keyboardDisconnected: String = text("Physicalキーボード未接続", "No hardware keyboard connected")
    public val keyboardHelp: String = text(
        "文字変換・IMEは使いません。SHIFT単独、左Control/F1→DEF、Esc→BREAK、Backspace→CLEAR。英数字・矢印・テンキーは物理位置で入力します。",
        "Uses physical key positions without text conversion or IME. Shift works alone. Left Control or F1 sends DEF, Esc sends BREAK and Backspace sends CLEAR. Letters, digits, arrows and keypad keys follow their physical positions.",
    )
    public val unassigned: String = text("未割当", "Unassigned")
    public val assignedKey: String = text("割当キー", "Assigned key")

    public val packageSize: String = text("ROM packageのサイズが不正です。", "Invalid ROM package size.")
    public val zipTruncated: String = text("ZIPが途中で切れています。", "Truncated ZIP file.")
    public val splitZip: String = text("分割ZIPには対応していません。", "Split ZIP files are unsupported.")
    public val zipEntries: String = text("ZIPのentry数・directoryが不正です。", "Invalid ZIP entry count or directory.")
    public val zipDirectory: String = text("ZIP directoryが不正です。", "Invalid ZIP directory.")
    public val zipUnsupported: String = text("未対応または不正なZIP entryです。", "Unsupported or invalid ZIP entry.")
    public val zipPath: String = text("ZIPに不正・重複したpathがあります。", "Invalid or duplicate ZIP path.")
    public val zipHeader: String = text("ZIP headerが一致しません。", "ZIP headers do not match.")
    public val zipEntryTruncated: String = text("ZIP entryが途中で切れています。", "Truncated ZIP entry.")
    public val zipMismatch: String = text("ZIPのサイズ・CRCが一致しません。", "ZIP size or checksum mismatch.")
    public val zipDuplicate: String = text("ZIP entryが重複しています。", "Duplicate ZIP entry.")
    public val zipCrc: String = text("ZIPのCRC・展開サイズが不正です。", "Invalid ZIP checksum or uncompressed size.")
    public val zipDirectoryData: String = text("ZIP directoryにデータがあります。", "Unexpected data in ZIP directory.")
    public val zipDirectoryLength: String = text("ZIP directoryの長さが不正です。", "Invalid ZIP directory length.")
    public val zipOpen: String = text("ZIP展開を開始できません。", "Could not start ZIP decompression.")
    public val zipDeflate: String = text("ZIPのdeflateデータが不正です。", "Invalid ZIP deflate data.")
    public val romSize: String = text("ROMファイルは32MiBまでです。", "ROM files must be 32 MiB or smaller.")
    public val noManifest: String = text("manifest.jsonがありません。", "Missing manifest.json.")
    public val manifestError: String = text("ROM manifestの形式が不正です。", "Invalid ROM manifest format.")
    public val unsupportedRom: String = text("未対応の機種のROM packageです。", "Unsupported ROM model.")
    public val manifestNumber: String = text("ROM manifestの数値が不正です。", "Invalid number in ROM manifest.")
    public val romReadError: String = text("ROMを読み込めませんでした。", "Could not read the ROM.")
    public val createSessionError: String = text("Sessionを生成できませんでした。", "Could not create a session.")
    public val invalidRom: String = text("保存ROMの機種・形式が不正です。", "Invalid saved ROM format or model.")
    public val wrongModel: String = text("保存ROMの機種が一致しません。", "Saved ROM model mismatch.")
    public val wrongDestination: String = text("保存先とROMの機種が一致しません。", "The ROM model does not match the destination.")
    public val importCanceled: String = text("取込みをキャンセルしました。", "Import canceled.")
    public val confirmReplace: String = text(
        "ROMを置換します。現在のRAMとロード済みプログラムは失われます。",
        "Replace the ROM? This will erase RAM and loaded programs.",
    )
    public val romInstalled: String = text("ROMを登録しました。", "ROM installed.")
    public val changeCanceled: String = text("変更をキャンセルしました。", "Change canceled.")
    public val confirmDelete: String = text(
        "保存ROMを削除します。現在のSession・RAMも破棄します。",
        "Delete the saved ROM? This will also discard the current session and RAM.",
    )
    public val deleted: String = text("ROMを削除しました。", "ROM deleted.")
    public val checkingSavedRom: String = text("保存ROMを確認しています…", "Checking saved ROM…")
    public val restored: String = text("保存ROMを復元しました。", "Saved ROM restored.")
    public val saveCurrentBasic: String = text("現在のBASICを保存します。", "Save the current BASIC program.")
    public val saveCurrentDump: String = text("現在のメモリをDMP形式で保存します。", "Save the current memory as a DMP file.")
    public val programTypes: String = text("bas／dmp／hex／ihxを選択してください。", "Choose a .bas, .dmp, .hex or .ihx file.")
    public val loadCanceled: String = text("ロードをキャンセルしました。", "Load canceled.")
    public val validating: String = text("読み込み・検証しています…", "Reading and validating…")
    public val preparing: String = text("保存データを準備しています…", "Preparing file…")
    public val chooseLocation: String = text("保存先を選択してください。", "Choose a save location.")
    public val saved: String = text(
        "ファイルへセーブしました。クラウド同期の完了を示すものではありません。",
        "File saved. Cloud sync may still be in progress.",
    )
    public val saveCanceled: String = text("セーブをキャンセルしました。", "Save canceled.")

    public val multiplier: String = text("倍", "×")
    public val pitchHelp: String = text("音高・テンポもCPU速度の倍率に追従します。", "Pitch and tempo change with CPU speed.")
    public val silentMode: String = text(
        "消音モードに従い、他アプリの音声と共存します。背景では再生しません。",
        "Respects silent mode and mixes with other audio. Sound stops in the background.",
    )
    public val retryAudio: String = text("音声を再試行", "Retry audio")
    public val retryOutput: String = text(
        "出力先の切断・音声エラー後は、PlayerでRunするかサウンドONで再試行できます。",
        "After a disconnection or audio error, choose Run or enable sound to retry.",
    )
    public val applyRam: String = text("RAM設定を適用して起動し直しますか？", "Restart to apply the RAM setting?")
    public val switchModel: String = text("機種を切り替えますか？", "Switch models?")
    public val restart: String = text("再起動", "Restart")
    public val switchAction: String = text("切替", "Switch")
    public val ramLoss: String = text(
        "現在のRAMとロード済みプログラムは失われます。登録ROMは保持します。",
        "RAM and loaded programs will be lost. Installed ROMs will be kept.",
    )
    public val selected: String = text("選択中", "Selected")
    public val unselected: String = text("未選択", "Not selected")

    public val storageHelp: String = text(
        "ROMは同梱していません。登録したROMはアプリ内に保存します。RAM・CPU状態はアプリ終了後に復元しません。",
        "ROMs are not included. Installed ROMs are stored in the app. RAM and CPU state are lost when you quit.",
    )
    public val model: String = text("機種", "Model")
    public val enabled: String = text("オン", "On")
    public val disabled: String = text("オフ", "Off")
    public val activeModel: String = text("起動中：", "Active model: ")
    public val series: String = text("シリーズ", "Series")
    public val verificationFailed: String = text("保存データを検証できません", "Could not verify saved data")
    public val replaceAndRun: String = text("置換して実行", "Replace and run")
    public val deleteAction: String = text("削除する", "Delete")
    public val replaceAction: String = text("ROMを置換", "Replace ROM")
    public val importAction: String = text("ROMを取り込む", "Import ROM")
    public val deleteSavedRom: String = text("保存ROMを削除", "Delete saved ROM")
    public val cancelImport: String = text("取込みをキャンセル", "Cancel import")
    public val chooseFileAction: String = text("ファイルを選択", "Choose a file")
    public val fileName: String = text("ファイル名", "File name")
    public val editing: String = text("入力中", "Editing")

    public val selectProgram: String = text("bas／dmp／hex／ihxファイルを選択してください。", "Choose a .bas, .dmp, .hex or .ihx file.")
    public val programSize: String = text("ファイルは2 MiBまでです。", "Files must be 2 MiB or smaller.")
    public val addressHelp: String = text(
        "0000〜FFFFの範囲で、終了を開始と同じか、それより大きい値にしてください。",
        "Use addresses from 0000 to FFFF. End must be greater than or equal to start.",
    )
    public val emptyBasic: String = text("保存できるBASICプログラムがありません。", "No BASIC program to save.")
    public val invalidName: String = text(
        "空欄、先頭のピリオド、スラッシュ、制御文字は使えません。長い名前は短くしてください。",
        "Avoid blank names, leading periods, slashes and control characters. Shorten long names.",
    )
    public val staleSession: String = text("Sessionが変わりました。ファイルを選び直してください。", "The session changed. Select the file again.")
    public val utf8Error: String = text("UTF-8として読み込めません。", "Cannot read the file as UTF-8.")
    public val stopFirst: String = text("CPUを停止してから操作してください。", "Pause the CPU first.")
    public val ramOnly: String = text(
        "ROM・LCDなどRAM以外の範囲は扱えません。",
        "Only RAM can be written. ROM, LCD and other regions are excluded.",
    )
    public val invalidRange: String = text("保存範囲が不正です。", "Invalid save range.")
    public val syntaxError: String = text("BASICの行番号・文字・構文を確認してください。", "Check BASIC line numbers, characters and syntax.")
    public val memoryError: String = text(
        "BASIC管理領域または容量が不正です。必要ならポケコン側でNEWを実行してください。",
        "Check BASIC memory and capacity. Run NEW on the pocket computer if necessary.",
    )
    public val decodeError: String = text(
        "BASICをテキストへ変換できません。管理情報・文字を確認してください。",
        "Cannot convert BASIC to text. Check its management data and characters.",
    )
    public val dumpError: String = text("DMPまたはIntel HEXの書式を確認してください。", "Check the DMP or Intel HEX format.")
    public val placementError: String = text(
        "RAM範囲・容量・ミラー重複を確認してください。メモリは変更していません。",
        "Check the RAM range, capacity and mirrored addresses. Memory is unchanged.",
    )
    public val machineMismatch: String = text("機種が一致しません。", "Model mismatch.")
    public val validationError: String = text(
        "プログラムの内容を検証できません。メモリは変更していません。",
        "Could not validate the program. Memory is unchanged.",
    )
    public val fileError: String = text("ファイルを読み込み・保存できませんでした。\n", "Could not read or save the file.\n")

    public val studioLink: String = text("GitHubでStudioを見る", "View Studio on GitHub")
    public val missingDocument: String = text("同梱文書を読み込めません。", "Could not open the bundled document.")
    public val unknownSymbol: String = text("無名シンボル", "Unlabeled indicator")
    public val leftShift: String = text("SHIFT（左）", "Left SHIFT")
    public val rightShift: String = text("SHIFT（右）", "Right SHIFT")
    public val pressed: String = text("押下中", "Pressed")
    public val released: String = text("解放", "Released")
    public val lit: String = text("点灯", "Lit")
    public val unlit: String = text("消灯", "Off")
}
