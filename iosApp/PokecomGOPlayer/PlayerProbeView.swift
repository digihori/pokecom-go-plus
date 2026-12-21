import SwiftUI
import UIKit
import PgpPlayer
import UniformTypeIdentifiers

struct PlayerProbeView: View {
    @ObservedObject var host: PlayerHost
    var updateOrientation: (Bool) -> Void = { _ in }
    @State private var trial: Pc1245TrialSession?
    @State private var information: String?
    @State private var playbackPanel: String?
    @State private var controllerPanel = false
    @State private var homeScrollPositions: [PlayerHomeLayout: String] = [:]
    var body: some View {
        Group {
            if let trial { Pc1245TrialView(session: trial) { self.trial = nil } }
            else if host.showHome { home }
            else { player }
        }
        .sheet(isPresented: Binding(get: { host.romPanelOpen }, set: { if !$0 { host.closeRomPanel() } })) { RomLibraryPanel(host: host) }
        .sheet(isPresented: Binding(get: { host.programPanelOpen }, set: { if !$0 && host.programPanelOpen { host.closeProgram() } }),
               onDismiss: host.programPanelDidDismiss) { ProgramPanel(host: host) }
        .alert("ロード完了", isPresented: Binding(get: { host.programLoadMessage != nil }, set: { if !$0 { host.dismissProgramLoadMessage() } })) {
            Button("閉じる", action: host.dismissProgramLoadMessage)
        } message: { Text(host.programLoadMessage ?? "") }
        .sheet(isPresented: Binding(get: { information != nil }, set: { if !$0 { information = nil } })) {
            if let information { InformationPanel(title: information) }
        }
        .sheet(isPresented: Binding(get: { playbackPanel != nil }, set: { if !$0 { playbackPanel = nil } })) {
            NavigationStack {
                Form {
                    if playbackPanel == "CPU速度" {
                        Picker("CPU速度", selection: Binding(get: { host.executionSpeed }, set: host.setExecutionSpeed)) {
                            ForEach(PlayerPlaybackPreferences.speeds, id: \.self) { Text($0 + "倍").tag($0) }
                        }.pickerStyle(.inline).accessibilityIdentifier("cpuSpeed")
                        Text("音高・テンポもCPU速度の倍率に追従します。")
                    } else {
                        Toggle("サウンド", isOn: Binding(get: { host.soundEnabled }, set: host.setSoundEnabled))
                            .accessibilityIdentifier("soundEnabled")
                        Text("消音モードに従い、他アプリの音声と共存します。背景では再生しません。")
                        if !host.audioMessage.isEmpty { Text(host.audioMessage) }
                        Button("音声を再試行") { host.setSoundEnabled(true) }
                            .disabled(!host.soundEnabled)
                        Text("出力先の切断・音声エラー後は、PlayerでRunするかサウンドONで再試行できます。")
                    }
                }.navigationTitle(playbackPanel ?? "設定").navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("戻る") { playbackPanel = nil } } }
            }
        }
        .sheet(isPresented: $controllerPanel) { ControllerSettingsPanel(input: host.input) }
        .alert(host.pendingMachineId == host.machine.id ? "RAM設定を適用して起動し直しますか？" : "機種を切り替えますか？", isPresented: Binding(get: { host.pendingMachineId != nil }, set: { if !$0 { host.cancelMachineSelection() } })) {
            Button(host.pendingMachineId == host.machine.id ? "再起動" : "切替", role: .destructive, action: host.confirmMachineSelection)
            Button("キャンセル", role: .cancel, action: host.cancelMachineSelection)
        } message: { Text("現在のRAMとロード済みプログラムは失われます。登録ROMは保持します。") }
        .onChange(of: information) { _ in host.releaseAllKeys() }
        .onAppear { updateOrientation(machineScreenVisible) }
        .onChange(of: machineScreenVisible) { updateOrientation($0) }
    }

    private var home: some View {
        NavigationStack {
            RememberingHomeScrollView(layout: host.homeLayout, position: Binding(
                get: { homeScrollPositions[host.homeLayout] },
                set: { if host.showHome { homeScrollPositions[host.homeLayout] = $0 } })) {
                VStack(alignment: .leading, spacing: 20) {
                    PlayerSetupGuide(accessibilityID: "homeSetupGuide")
                    HStack {
                        Text("機種を選択").font(.headline)
                        Spacer()
                        ForEach(PlayerHomeLayout.allCases, id: \.self) { layout in
                            Button { host.setHomeLayout(layout) } label: {
                                Label(layout.label, systemImage: layout == .tiles ? "square.grid.2x2" : "list.bullet")
                                    .font(.subheadline)
                            }
                            .buttonStyle(.bordered)
                            .tint(host.homeLayout == layout ? .accentColor : .secondary)
                            .accessibilityIdentifier("homeLayout-" + layout.rawValue)
                            .accessibilityValue(host.homeLayout == layout ? "選択中" : "未選択")
                            .accessibilityAddTraits(host.homeLayout == layout ? .isSelected : [])
                        }
                    }
                    if !host.audioMessage.isEmpty { Text(host.audioMessage).font(.callout) }
                    LazyVGrid(columns: host.homeLayout == .tiles ? [GridItem(.adaptive(minimum: 160), spacing: 16, alignment: .top)] : [GridItem(.flexible())],
                              alignment: .leading, spacing: 16) {
                        ForEach(AppleMachineCatalog.shared.homeMachines, id: \.id) { series in
                            machineCard(series)
                                .id(series.id)
                                .background(GeometryReader { geometry in
                                    Color.clear.preference(key: HomeMachineFrames.self,
                                        value: [series.id: geometry.frame(in: .named("homeMachines"))])
                                })
                        }
                    }.disabled(host.isBusy)
                    if host.isBusy { ProgressView() }
                    Text("ROMは同梱していません。登録したROMはアプリ内に保存します。RAM・CPU状態はアプリ終了後に復元しません。")
                        .font(.callout)
                    if !host.romMessage.isEmpty { Text(host.romMessage) }
                }.padding().frame(maxWidth: .infinity, alignment: .leading)
            }
            .navigationTitle("Pokecom SC61 Player").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .primaryAction) {
                HomeNativeMenu(isBusy: host.isBusy, openRom: host.openRomPanel,
                    openPlayback: { playbackPanel = $0 }, openController: { controllerPanel = true },
                    openInformation: { information = $0 })
                    .frame(width: 44, height: 44)
            } }
        }
    }

    private var machineScreenVisible: Bool {
        trial != nil || (!host.showHome && !host.romPanelOpen && (!host.programPanelOpen || (host.programSaving && !host.programSaveBasic)) &&
            information == nil && playbackPanel == nil && !controllerPanel)
    }

    @ViewBuilder private func machineCard(_ series: AppleMachineInfo) -> some View {
        let model = host.selectedModel(series.id)
        Group {
            if host.homeLayout == .tiles {
                VStack(alignment: .leading, spacing: 12) {
                    machineSummary(series)
                    machineActions(series, model: model, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
                }.frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack(spacing: 16) {
                    machineSummary(series).frame(maxWidth: .infinity, alignment: .leading)
                    machineActions(series, model: model, alignment: .trailing)
                }
            }
        }.padding().frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.secondary.opacity(0.08)).cornerRadius(12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("machineCard-" + series.id)
    }

    private func machineSummary(_ series: AppleMachineInfo) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            if AppleMachineCatalog.shared.models(id: series.id).count > 1 {
                Picker("機種", selection: Binding(get: { host.selectedModel(series.id) }, set: host.requestMachineSelection)) {
                    ForEach(AppleMachineCatalog.shared.models(id: series.id), id: \.id) { machine in
                        Text(machine.displayName).tag(machine.id)
                    }
                }.labelsHidden().accessibilityIdentifier("model-" + series.id)
            } else { Text(series.displayName).font(.headline) }
            let model = host.selectedModel(series.id)
            if host.supportsRamUnlock(model) {
                Button {
                    host.setRamUnlocked(model, !host.ramUnlocked(model))
                } label: {
                    Label("RAM制限解除", systemImage: host.ramUnlocked(model) ? "checkmark.square" : "square")
                        .font(.caption).foregroundStyle(.secondary)
                        .padding(.vertical, 6)
                }.buttonStyle(.plain)
                    .accessibilityValue(host.ramUnlocked(model) ? "オン" : "オフ")
                    .accessibilityIdentifier("ramUnlock-" + model)
            }
            Text(host.hasRom(series.id) ? "登録済み" : "ROM未登録").font(.subheadline)
            if host.isRunningSeries(series.id) { Text("起動中：" + host.machine.displayName).font(.caption) }
        }
    }

    private func machineActions(_ series: AppleMachineInfo, model: String, alignment: HorizontalAlignment) -> some View {
        VStack(alignment: alignment, spacing: 4) {
            machineAction(series, model: model)
            if series.id == "pc-1245" {
                Button("ROMなしで試す") { trial = Pc1245TrialSession() }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("pc1245Trial")
            }
        }
    }

    @ViewBuilder private func machineAction(_ series: AppleMachineInfo, model: String) -> some View {
        if host.hasRom(series.id) || (host.isRunningSeries(series.id) && host.machine.id == model) {
            Button("プレイ") { host.playMachine(model) }.buttonStyle(.borderedProminent)
                .accessibilityIdentifier(series.id == "pc-1245" ? "playPC1245" : "play-" + series.id)
        } else {
            Button("ROMを登録") { host.requestMachineSelection(model); host.openRomPicker() }.buttonStyle(.borderedProminent)
                .accessibilityIdentifier(series.id == "pc-1245" ? "romImport" : "romImport-" + series.id)
        }
    }

    private var player: some View {
        GeometryReader { geometry in
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    Text(host.machine.displayName).font(.headline)
                    Spacer(minLength: 0)
                    Button(action: host.toggleRunState) { Text(host.status.runState).font(.caption.monospaced()) }
                        .frame(minWidth: 80, minHeight: 44)
                        .accessibilityIdentifier("runState")
                        .disabled(host.status.runState == "FAULTED")
                    Spacer(minLength: 0)
                    if host.showsRunProToggle {
                        RunProButton(label: host.modeToggleLabel, accessibilityID: "pro", action: host.toggleOperatingMode)
                    }
                    PlayerNativeMenu(host: host).frame(width: 44, height: 44)
                }.lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal, 8).frame(minHeight: 52)
                if !host.audioMessage.isEmpty {
                    Text(host.audioMessage).font(.caption).padding(.horizontal, 8)
                        .accessibilityIdentifier("audioMessage")
                }
                if let skin = host.skin, let lcd = host.lcd {
                    PlayerSkinSurface(host: host, skin: skin, lcd: lcd)
                        .id(host.machine.id)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .onChange(of: geometry.size) { _ in host.releaseAllKeys() }
            .onChange(of: geometry.safeAreaInsets) { _ in host.releaseAllKeys() }
        }
        .defersSystemGestures(on: [.bottom, .horizontal])
        .background(PhysicalKeyboardShield(host: host).frame(width: 1, height: 1))
        .background(Color.black.ignoresSafeArea()).foregroundStyle(.white).statusBarHidden()
        .onAppear { UIDevice.current.beginGeneratingDeviceOrientationNotifications() }
        .onDisappear {
            UIDevice.current.endGeneratingDeviceOrientationNotifications()
            host.releaseAllKeys()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in host.releaseAllKeys() }
    }
}

private struct RomLibraryPanel: View {
    @ObservedObject var host: PlayerHost
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Picker("シリーズ", selection: Binding(get: { host.selectedMachine.romId }, set: { host.requestMachineSelection(host.selectedModel($0)) })) {
                        ForEach(AppleMachineCatalog.shared.homeMachines, id: \.id) { series in
                            Text(AppleMachineCatalog.shared.models(id: series.id).map { $0.displayName }.joined(separator: " / ")).tag(series.id)
                        }
                    }.disabled(host.awaitingReplacement || host.awaitingDeletion)
                    Text(host.selectedMachine.displayName).font(.title2)
                    Text(host.selectedRomSourceName ?? (host.hasSavedRom ? "保存データを検証できません" : "未登録"))
                        .accessibilityIdentifier("romSourceName")
                    Text(host.romMessage).accessibilityIdentifier("romMessage")
                    if host.isBusy { ProgressView() }
                    if host.awaitingReplacement {
                        Button("置換して実行", role: .destructive, action: host.confirmRomInstall)
                            .accessibilityIdentifier("confirmRomReplacement")
                        Button("キャンセル", action: host.cancelRomChange)
                    } else if host.awaitingDeletion {
                        Button("削除する", role: .destructive, action: host.confirmRomDeletion)
                            .accessibilityIdentifier("confirmRomDeletion")
                        Button("キャンセル", action: host.cancelRomChange)
                    } else {
                        Button(host.hasSavedRom ? "ROMを置換" : "ROMを取り込む", action: host.openRomPicker)
                            .accessibilityIdentifier("romImportManager")
                        Button("保存ROMを削除", role: .destructive, action: host.requestRomDeletion)
                            .accessibilityIdentifier("deleteROM").disabled(!host.hasSavedRom)
                    }
                }.padding().disabled(host.isBusy)
                if host.canCancelRomRead {
                    Button("取込みをキャンセル", action: host.cancelRomRead)
                        .accessibilityIdentifier("cancelRomRead").padding()
                }
            }.navigationTitle("ROM管理").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) {
                    Button("閉じる", action: host.closeRomPanel).disabled(host.isBusy)
                } }
        }.interactiveDismissDisabled(host.isBusy)
            .sheet(isPresented: $host.pickerPresented) {
                PlayerDocumentPicker(onSelect: host.importRom, onCancel: host.cancelRomPicker)
            }
    }
}

struct PlayerDocumentPicker: UIViewControllerRepresentable {
    var exportURL: URL? = nil
    let onSelect: (URL) -> Void
    let onCancel: () -> Void
    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }
    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker: UIDocumentPickerViewController
        if let exportURL {
            picker = UIDocumentPickerViewController(forExporting: [exportURL], asCopy: true)
            picker.title = exportURL.lastPathComponent
        }
        else {
            picker = UIDocumentPickerViewController(forOpeningContentTypes: [.data], asCopy: true)
        }
        // Let Files restore its last location, including third-party providers.
        // Import-copy URLs refer to a temporary copy, not the original folder.
        picker.allowsMultipleSelection = false
        picker.delegate = context.coordinator
        return picker
    }
    func updateUIViewController(_ uiViewController: UIDocumentPickerViewController, context: Context) {}
    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let parent: PlayerDocumentPicker
        private var completed = false
        init(parent: PlayerDocumentPicker) { self.parent = parent }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
            guard !completed else { return }; completed = true
            if let url = urls.first { parent.onSelect(url) } else { parent.onCancel() }
        }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
            guard !completed else { return }; completed = true
            parent.onCancel()
        }
    }
}

private struct ProgramPanel: View {
    @ObservedObject var host: PlayerHost
    @State private var editingStart = true
    @FocusState private var editingFileName: Bool
    var body: some View {
        NavigationStack {
            VStack(spacing: 8) {
                if host.programSaving && !host.programSaveBasic {
                    ScrollView([.horizontal, .vertical]) {
                        HStack(alignment: .top, spacing: 12) {
                            VStack(spacing: 8) {
                                addressButton("開始", value: host.dumpStart, active: editingStart, id: "dumpStart") { editingStart = true }
                                addressButton("終了", value: host.dumpEnd, active: !editingStart, id: "dumpEnd") { editingStart = false }
                                Text(rangeMessage).font(.caption)
                                programNameField
                                statusMessage.font(.caption)
                            }.frame(width: 180)
                            VStack(spacing: 4) {
                                ForEach(["CDEF", "89AB", "4567", "0123"], id: \.self) { row in
                                    HStack(spacing: 4) {
                                        ForEach(Array(row), id: \.self) { key in
                                            Button(String(key)) { append(key) }
                                                .font(.system(.title3, design: .monospaced))
                                                .frame(width: 44, height: 44)
                                                .background(Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: 10))
                                                .accessibilityIdentifier("hex-" + String(key))
                                        }
                                    }
                                }
                            }
                            VStack(spacing: 4) {
                                Button("⌫") {
                                    if editingStart { host.dumpStart = String(host.dumpStart.dropLast()) }
                                    else { host.dumpEnd = String(host.dumpEnd.dropLast()) }
                                }.accessibilityLabel("1文字削除")
                                Button("クリア") { if editingStart { host.dumpStart = "" } else { host.dumpEnd = "" } }
                            }.font(.caption).lineLimit(1).buttonStyle(.bordered).frame(width: 70)
                        }.padding(8)
                    }.scrollDismissesKeyboard(.interactively)
                } else {
                    Form {
                        if host.programSaving { programNameField }
                        statusMessage
                        if !host.programSaving && !host.programBusy { Button("ファイルを選択", action: host.chooseProgramFile) }
                    }.scrollDismissesKeyboard(.interactively)
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if host.programSaving {
                    HStack {
                        Spacer()
                        Button("キャンセル", action: host.closeProgram)
                        Button("保存") {
                            editingFileName = false
                            host.prepareProgramExport(basic: host.programSaveBasic, start: host.dumpStart, end: host.dumpEnd)
                        }
                        .disabled(host.programBusy || host.programExportName == nil || !canSaveProgram)
                        .accessibilityIdentifier("exportProgram")
                    }.padding(12).background(.bar)
                }
            }
            .navigationTitle(host.programSaving ? (host.programSaveBasic ? "BASICを保存" : "マシン語を保存") : "ロード")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("閉じる", action: host.closeProgram) } }

        }
        .background(PanelAppearance { host.programPanelDidAppear() }.frame(width: 0, height: 0))
        .sheet(item: $host.programDocument, onDismiss: host.programDocumentDidDismiss) { document in
            switch document {
            case .importing:
                PlayerDocumentPicker(onSelect: host.importProgram, onCancel: host.cancelProgramPicker)
            case .exporting(let url):
                PlayerDocumentPicker(exportURL: url, onSelect: { _ in host.finishProgramExport(saved: true) },
                                     onCancel: { host.finishProgramExport(saved: false) })
            }
        }
    }
    private var dumpRange: ClosedRange<Int32>? {
        IosProgramFiles.dumpRange(start: host.dumpStart, end: host.dumpEnd)
    }
    private var canSaveProgram: Bool {
        host.programSaveBasic ? host.canSaveBasic : dumpRange != nil
    }
    private var rangeMessage: String {
        guard let dumpRange else { return "0000〜FFFF・開始≦終了" }
        let count = dumpRange.count
        return count == 1 ? "1 byte" : "\(count) bytes（終了を含む）"
    }
    private var programNameField: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("ファイル名").font(.caption)
            HStack {
                TextField("ファイル名", text: $host.programFileName)
                    .textFieldStyle(.roundedBorder)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($editingFileName)
                    .submitLabel(.done)
                    .onSubmit { editingFileName = false }
                    .accessibilityIdentifier("programFileName")
                    .disabled(host.programBusy)
                Text(host.programExportExtension).font(.caption)
            }
            if host.programExportName == nil {
                Text(ProgramIssue.file(.invalidName).userMessage)
                    .font(.caption).foregroundStyle(.red)
            }
        }
    }
    @ViewBuilder private var statusMessage: some View {
        if let issue = host.programIssue { Text(issue.userMessage).foregroundStyle(.red).accessibilityIdentifier("programError") }
        else { Text(host.programMessage).accessibilityIdentifier("programMessage") }
        if host.programBusy { ProgressView() }
    }
    private func addressButton(_ title: String, value: String, active: Bool, id: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title)
                Text(value + String(repeating: "_", count: max(0, 4 - value.count))).monospaced()
            }.frame(maxWidth: .infinity, minHeight: 44)
        }.buttonStyle(.bordered).tint(active ? .accentColor : .secondary)
            .accessibilityIdentifier(id).accessibilityValue(active ? "入力中" : "")
    }
    private func append(_ key: Character) {
        let current = editingStart ? host.dumpStart : host.dumpEnd
        guard current.count < 4 else { return }
        let next = current + String(key)
        if editingStart { host.dumpStart = next } else { host.dumpEnd = next }
        if next.count == 4 { editingStart.toggle() }
    }

}

private extension ProgramIssue {
    var userMessage: String {
        switch self {
        case .file(let error):
            switch error {
            case .unsupportedExtension: return "bas／dmp／hex／ihxファイルを選択してください。"
            case .tooLarge: return "ファイルは2 MiBまでです。"
            case .invalidAddress: return "0000〜FFFFの範囲で、終了を開始と同じか、それより大きい値にしてください。"
            case .emptyBasic: return "保存できるBASICプログラムがありません。"
            case .invalidName: return "空欄、先頭のピリオド、スラッシュ、制御文字は使えません。長い名前は短くしてください。"
            case .staleSession: return "Sessionが変わりました。ファイルを選び直してください。"
            }
        case .shared(let error):
            if error is PlayerProgramErrorInvalidUtf8 { return "UTF-8として読み込めません。" }
            if error is PlayerProgramErrorNotPaused { return "CPUを停止してから操作してください。" }
            if error is PlayerProgramErrorNonRam { return "ROM・LCDなどRAM以外の範囲は扱えません。" }
            if error is PlayerProgramErrorInvalidRange { return "保存範囲が不正です。" }
            if error is PlayerProgramErrorBasicCompile { return "BASICの行番号・文字・構文を確認してください。" }
            if error is PlayerProgramErrorBasicMemory { return "BASIC管理領域または容量が不正です。必要ならポケコン側でNEWを実行してください。" }
            if error is PlayerProgramErrorBasicDecode { return "BASICをテキストへ変換できません。管理情報・文字を確認してください。" }
            if error is PlayerProgramErrorDumpParse { return "DMPのアドレス・16進データの書式を確認してください。" }
            if error is PlayerProgramErrorPlacement { return "RAM範囲・容量・ミラー重複を確認してください。メモリは変更していません。" }
            if error is PlayerProgramErrorWrongMachine { return "機種が一致しません。" }
            return "プログラムの内容を検証できません。メモリは変更していません。"
        case .io(let message): return "ファイルを読み込み・保存できませんでした。\n" + message
        }
    }
}

private struct PlayerSetupGuide: View {
    let accessibilityID: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("ROMは同梱していません。準備・登録の手順はこちら。")
                .font(.callout)
            Link("はじめに・ROMの準備方法 / Setup guide（外部）",
                 destination: URL(string: "https://digihori.github.io/pokecom-go-plus/player/")!)
                .buttonStyle(.bordered)
                .accessibilityIdentifier(accessibilityID)
        }
    }
}

private struct InformationPanel: View {
    let title: String
    private var versionLabel: String {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
        return "Pokecom SC61 Player \(version) (\(build))"
    }
    @Environment(\.dismiss) private var dismiss
    private var files: [String] {
        switch title {
        case "Playerとは": return ["PLAYER_HELP_IOS.md"]
        case "Studioについて": return ["PLAYER_STUDIO_GUIDE.md"]
        case "プライバシーポリシー": return ["PLAYER_PRIVACY_POLICY_IOS.md"]
        default: return ["LICENSE", "THIRD_PARTY_NOTICES.md", "licenses/HIDAPI.txt", "licenses/LWJGL.txt", "licenses/SDL.txt", "licenses/libffi.txt"]
        }
    }
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if title == "Playerとは" {
                        PlayerSetupGuide(accessibilityID: "helpSetupGuide")
                    }
                    if title == "バージョン・ライセンス" {
                        Text(versionLabel)
                    }
                    ForEach(files, id: \.self) { file in InformationDocument(file: file) }
                    if title == "Studioについて" {
                        Link("GitHubでStudioを見る", destination: URL(string: "https://github.com/digihori/pokecom-go-plus")!)
                    }
                }.padding().frame(maxWidth: .infinity, alignment: .leading)
            }.navigationTitle(title).navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("戻る") { dismiss() } } }
        }
    }
}

private struct InformationDocument: View {
    let file: String
    private var paragraphs: [String] {
        let url = Bundle.main.bundleURL.appendingPathComponent("PlayerInformation/" + file)
        let text = (try? String(contentsOf: url, encoding: .utf8)) ?? "同梱文書を読み込めません。"
        return text.components(separatedBy: "\n\n")
    }
    var body: some View {
        ForEach(Array(paragraphs.enumerated()), id: \.offset) { item in
            if item.element.hasPrefix("#") {
                Text(item.element.drop(while: { $0 == "#" || $0 == " " }))
                    .font(.headline).textSelection(.enabled)
            } else if file == "LICENSE" || file.hasSuffix(".txt") {
                Text(verbatim: item.element).font(.system(.body, design: .monospaced)).textSelection(.enabled)
            } else {
                Text((try? AttributedString(markdown: item.element)) ?? AttributedString(item.element))
                    .textSelection(.enabled)
            }
        }
    }
}

private struct HomeMachineFrames: PreferenceKey {
    static var defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) {
        value.merge(nextValue(), uniquingKeysWith: { _, next in next })
    }
}

/// Retain a machine anchor outside the home subtree, which is removed during play.
/// Anchoring by machine also survives the portrait/landscape column-count change.
private struct RememberingHomeScrollView<Content: View>: View {
    let layout: PlayerHomeLayout
    @Binding var position: String?
    @ViewBuilder let content: () -> Content
    @State private var restoring = true
    @State private var restoreAnchor: String?

    var body: some View {
        GeometryReader { geometry in
            ScrollViewReader { proxy in
                ScrollView { content() }
                    .coordinateSpace(name: "homeMachines")
                    .accessibilityIdentifier("homeMachineScroll")
                    .onPreferenceChange(HomeMachineFrames.self) { frames in
                        guard !restoring, restoreAnchor == nil else { return }
                        let visibleTop = geometry.safeAreaInsets.top
                        let visibleBottom = geometry.size.height - geometry.safeAreaInsets.bottom
                        let visible = frames.filter { $0.value.maxY > visibleTop && $0.value.minY < visibleBottom }
                            .sorted { a, b in
                                abs(a.value.minY - b.value.minY) > 1 ? a.value.minY < b.value.minY : a.value.minX < b.value.minX
                            }
                        guard let first = visible.first else { return }
                        let start = AppleMachineCatalog.shared.homeMachines.first?.id
                        position = first.key == start && first.value.minY >= visibleTop ? nil : first.key
                    }
                    .onAppear {
                        restoreAnchor = position
                        restore(using: proxy)
                    }
                    .onDisappear { restoring = true }
                    .onChange(of: geometry.size) { _ in restore(using: proxy) }
                    .onChange(of: layout) { _ in
                        restoreAnchor = position
                        restore(using: proxy)
                    }
                    .simultaneousGesture(DragGesture(minimumDistance: 1).onChanged { _ in
                        restoreAnchor = nil
                        restoring = false
                    })
            }
        }
    }

    private func restore(using proxy: ScrollViewProxy) {
        restoring = true
        let anchor = restoreAnchor
        DispatchQueue.main.async {
            if let anchor { proxy.scrollTo(anchor, anchor: .top) }
            DispatchQueue.main.async { restoring = false }
        }
    }
}

private struct RunProButton: View {
    let label: String
    let accessibilityID: String
    let action: () -> Void

    var body: some View {
        Button(label, action: action)
            .frame(minWidth: 44, minHeight: 44)
            .background(Color(red: 0.1, green: 0.37, blue: 0.13))
            .clipShape(Circle())
            .accessibilityIdentifier(accessibilityID)
    }
}

private struct Pc1245TrialView: View {
    let session: Pc1245TrialSession
    @State private var lcd: PlayerDisplayFrame?
    @Environment(\.scenePhase) private var scenePhase
    let onClose: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                Text("PC-1245 体験モード").font(.headline)
                Spacer()
                RunProButton(label: session.operatingMode == .program ? "PRO" : "RUN", accessibilityID: "trialOperatingMode") {
                    session.toggleOperatingMode()
                    lcd = session.displayFrame()
                }
                Button("ホームへ戻る", action: onClose).frame(minHeight: 44)
            }.lineLimit(1).minimumScaleFactor(0.7).padding(.horizontal, 8).frame(minHeight: 52)
            Pc1245TrialSkinSurface(session: session, lcd: lcd ?? session.displayFrame(),
                                   active: scenePhase == .active) { lcd = session.displayFrame() }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .background(TrialKeyboardShield(session: session, active: scenePhase == .active) {
            lcd = session.displayFrame()
        }.frame(width: 1, height: 1))
        .background(Color.black.ignoresSafeArea())
        .foregroundStyle(.white)
        .statusBarHidden()
        .task(id: scenePhase == .active && session.isExecuting) {
            while scenePhase == .active && session.isExecuting && !Task.isCancelled {
                do { try await Task.sleep(nanoseconds: 16_666_667) }
                catch { return }
                if session.advance() { lcd = session.displayFrame() }
            }
        }
        .task(id: scenePhase == .active) {
            guard scenePhase == .active else {
                session.releaseAllKeys()
                return
            }
            var blinkTime = 0
            while !Task.isCancelled {
                do { try await Task.sleep(nanoseconds: 40_000_000) }
                catch { return }
                let repeated = session.advanceKeyRepeat(elapsedMilliseconds: 40)
                blinkTime += 40
                var blink = false
                if blinkTime >= 250 {
                    blinkTime -= 250
                    blink = session.blinkCursor()
                }
                if repeated || blink { lcd = session.displayFrame() }
            }
        }
    }
}

private struct TrialKeyboardShield: UIViewRepresentable {
    let session: Pc1245TrialSession
    let active: Bool
    let refresh: () -> Void

    func makeUIView(context: Context) -> TrialKeyCaptureView { TrialKeyCaptureView() }

    func updateUIView(_ view: TrialKeyCaptureView, context: Context) {
        view.receiving = active
        view.onKeyCommand = { input in
            let text = input == UIKeyCommand.inputEscape ? "\u{1b}" : input
            if session.physicalInput(text: text, down: true) { refresh() }
        }
        view.onCancel = { session.cancelPhysicalKeys() }
        view.onFocus = { focused in if !focused { session.cancelPhysicalKeys() } }
        view.onPhysicalKey = { key, down in
            guard !down || !key.modifierFlags.contains(.control) else { return false }
            let text: String
            switch key.keyCode.rawValue {
            case 40, 88, 158: text = "\n" // Return, keypad Enter, extended Return
            case 42: text = "\u{8}"   // Backspace
            case 76: text = "\u{7f}"  // Delete
            case 80: text = "\u{1c}"  // Left
            case 79: text = "\u{1d}"  // Right
            case 82: text = "\u{1e}"  // Up
            case 81: text = "\u{1f}"  // Down
            case 41, 72: text = "\u{1b}" // Escape, Pause
            default: text = key.characters
            }
            let owner = "physical:\(key.keyCode.rawValue)"
            guard session.physicalKey(text: text, owner: owner, down: down) else { return false }
            if down { refresh() }
            return true
        }
        if active && view.window != nil && !view.isFirstResponder { view.becomeFirstResponder() }
        else if !active && view.isFirstResponder { view.resignFirstResponder() }
    }
}

private struct Pc1245TrialSkinSurface: UIViewRepresentable {
    let session: Pc1245TrialSession
    let lcd: PlayerDisplayFrame
    let active: Bool
    let refresh: () -> Void

    func makeUIView(context: Context) -> PlayerSkinView {
        PlayerSkinView(skin: session.skin, machine: AppleMachineCatalog.shared.find(id: "pc-1245")!)
    }

    func updateUIView(_ view: PlayerSkinView, context: Context) {
        view.router.onPress = { key, owner in
            guard session.press(keyName: key, owner: owner) else { return false }
            refresh()
            return true
        }
        view.router.onRelease = { owner in session.release(owner: owner) }
        if !active { view.router.cancel() }
        view.update(lcd: lcd, mode: .fullDevice, operatingMode: session.operatingMode == .program ? "PRO" : "RUN",
                    pressedKeys: [], inputEpoch: 0, active: active, lcdText: session.displayText)
    }

    static func dismantleUIView(_ view: PlayerSkinView, coordinator: ()) { view.router.cancel() }
}

private struct PlayerSkinSurface: UIViewRepresentable {
    @ObservedObject var host: PlayerHost
    let skin: SkinDefinition
    let lcd: PlayerDisplayFrame
    func makeUIView(context: Context) -> PlayerSkinView {
        let view = PlayerSkinView(skin: skin, machine: host.machine)
        view.router.onPress = { [weak host] key, owner in host?.press(keyName: key, owner: owner) ?? false }
        view.router.onRelease = { [weak host] owner in host?.release(owner: owner) }
        return view
    }
    func updateUIView(_ view: PlayerSkinView, context: Context) {
        view.update(lcd: lcd, mode: host.presentationMode, operatingMode: host.status.operatingMode,
                    pressedKeys: host.pressedKeys, inputEpoch: host.inputEpoch, active: host.isActive)
    }
    static func dismantleUIView(_ view: PlayerSkinView, coordinator: ()) { view.router.cancel() }
}

extension SkinRect {
    var cgRect: CGRect { CGRect(x: CGFloat(x), y: CGFloat(y), width: CGFloat(width), height: CGFloat(height)) }
}

/// One token per finger, with screen-point tolerance for small keys and finger movement.
/// Leaving the original key releases it; sliding never presses a different key.
@MainActor
final class SkinTouchRouter {
    let skin: SkinDefinition
    var placement: SkinPlacement?
    var inputBounds: CGRect?
    var enabled = true
    var onPress: (String, String) -> Bool = { _, _ in false }
    var onRelease: (String) -> Void = { _ in }
    private(set) var owners: [String: String] = [:]
    init(skin: SkinDefinition) { self.skin = skin }
    private func screenRect(_ bounds: SkinRect, placement p: SkinPlacement) -> CGRect {
        CGRect(x: CGFloat(p.screenX(skinX: bounds.x)), y: CGFloat(p.screenY(skinY: bounds.y)),
               width: CGFloat(bounds.width * p.scale), height: CGFloat(bounds.height * p.scale))
    }
    func begin(owner: String, point: CGPoint) {
        guard enabled, let p = placement, p.mode != .controllerDisplay,
              (inputBounds ?? p.viewport.cgRect).contains(point) else { return }
        let local = CGPoint(x: CGFloat(p.skinX(screenX: Float(point.x))),
                            y: CGFloat(p.skinY(screenY: Float(point.y))))
        // Exact hits win. In gaps, choose the closest key edge within six screen points.
        // Screen points keep the tolerance consistent across devices and skin scales.
        let exact = skin.keyRegions.first(where: { $0.bounds.cgRect.contains(local) })
        let nearby = skin.keyRegions.compactMap { key -> (SkinKeyRegion, CGFloat)? in
            let rect = screenRect(key.bounds, placement: p)
            let dx = max(rect.minX - point.x, 0, point.x - rect.maxX)
            let dy = max(rect.minY - point.y, 0, point.y - rect.maxY)
            let distance = dx * dx + dy * dy
            return distance <= 36 ? (key, distance) : nil
        }.min { $0.1 < $1.1 }?.0
        guard let key = exact ?? nearby else { return }
        if onPress(key.key.name, owner) { owners[owner] = key.id }
    }
    func move(owner: String, point: CGPoint) {
        guard let name = owners[owner], let p = placement,
              let key = skin.keyRegions.first(where: { $0.id == name }) else { return }
        let retained = screenRect(key.bounds, placement: p).insetBy(dx: -8, dy: -8)
        if !(inputBounds ?? p.viewport.cgRect).contains(point) || !retained.contains(point) { end(owner: owner) }
    }
    func end(owner: String) {
        if owners.removeValue(forKey: owner) != nil { onRelease(owner) }
    }
    func cancel() {
        let tokens = Array(owners.keys)
        owners.removeAll()
        tokens.forEach(onRelease)
    }
    /// Host already released these inputs on pause/reset/rotation/display change.
    func discard() { owners.removeAll() }
}

@MainActor
private final class SkinKeyAccessibility: UIAccessibilityElement {
    var activate: () -> Bool = { false }
    override func accessibilityActivate() -> Bool { activate() }
}

@MainActor
final class PlayerSkinView: UIView {
    let skin: SkinDefinition
    let router: SkinTouchRouter
    private let image: UIImage?
    private let machine: AppleMachineInfo
    private var lcd: PlayerDisplayFrame?
    private var mode: PgpPlayer.PresentationMode = .fullDevice
    private var operatingMode = "RUN"
    private var pressedKeys: Set<String> = []
    private var inputEpoch = -1
    private var touchOwners: [ObjectIdentifier: String] = [:]
    private var highlights: [String: CAShapeLayer] = [:]
    private var keyElements: [String: SkinKeyAccessibility] = [:]
    private var displayElement: UIAccessibilityElement?
    private var lcdText: String?
    private var modeElement: UIAccessibilityElement?
    private var symbolElements: [String: UIAccessibilityElement] = [:]
    private var layoutSize = CGSize.zero
    private let activeColor = UIColor(red: 38/255, green: 53/255, blue: 44/255, alpha: 1)
    private let panelColor = UIColor(red: 183/255, green: 200/255, blue: 167/255, alpha: 1)

    init(skin: SkinDefinition, machine: AppleMachineInfo = AppleMachineCatalog.shared.defaultMachine) {
        self.machine = machine
        image = UIImage(named: machine.skinImageName)
        self.skin = skin
        router = SkinTouchRouter(skin: skin)
        super.init(frame: .zero)
        isMultipleTouchEnabled = true
        isAccessibilityElement = false
        backgroundColor = .black
        clipsToBounds = true
        contentMode = .redraw
        for key in skin.keyRegions {
            let overlay = CAShapeLayer()
            overlay.fillColor = UIColor.white.cgColor
            overlay.opacity = 0
            layer.addSublayer(overlay)
            highlights[key.id] = overlay
        }
    }
    required init?(coder: NSCoder) { fatalError("Use init(skin:)") }

    func update(lcd: PlayerDisplayFrame, mode: PgpPlayer.PresentationMode, operatingMode: String,
                pressedKeys: Set<String>, inputEpoch: Int, active: Bool, lcdText: String? = nil) {
        let changedMode = self.mode != mode
        if self.inputEpoch != inputEpoch {
            router.discard()
            touchOwners.removeAll()
            self.inputEpoch = inputEpoch
        }
        self.lcd = lcd
        self.lcdText = lcdText
        self.operatingMode = operatingMode
        self.pressedKeys = pressedKeys
        self.mode = mode
        router.enabled = active && mode != .controllerDisplay
        if changedMode { layoutSize = .zero; setNeedsLayout() }
        updateHighlights()
        updateAccessibilityValues()
        setNeedsDisplay()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0, bounds.height > 0, layoutSize != bounds.size else { return }
        if !router.owners.isEmpty {
            let oldTokens = Array(router.owners.keys)
            router.discard()
            touchOwners.removeAll()
            // Avoid publishing SwiftUI state during its layout pass. Tokens are unique per down.
            DispatchQueue.main.async { [weak self] in oldTokens.forEach { self?.router.onRelease($0) } }
        }
        layoutSize = bounds.size
        router.inputBounds = bounds
        let sideInset: Float = mode == .controllerDisplay ? 0 : Float(min(12, bounds.width / 4))
        router.placement = SkinLayoutEngine.shared.calculate(definition: skin, request: SkinLayoutRequest(
            availableSize: SkinSize(width: Float(bounds.width), height: Float(bounds.height)),
            // Keep outer keys clear of screen-edge gestures and leave room for touch tolerance.
            safeInsets: SkinInsets(left: sideInset, top: 0, right: sideInset,
                                  bottom: mode == .controllerDisplay ? 0 : Float(min(12, bounds.height / 4))), mode: mode))
        rebuildAccessibility()
        updateHighlights()
        setNeedsDisplay()
    }

    func screenRect(_ rect: SkinRect) -> CGRect {
        guard let p = router.placement else { return .zero }
        return CGRect(x: CGFloat(p.screenX(skinX: rect.x)), y: CGFloat(p.screenY(skinY: rect.y)),
                      width: CGFloat(rect.width * p.scale), height: CGFloat(rect.height * p.scale))
    }

    override func draw(_ rect: CGRect) {
        guard let p = router.placement, let cg = UIGraphicsGetCurrentContext(), let lcd else { return }
        cg.saveGState()
        cg.clip(to: p.viewport.cgRect)
        cg.translateBy(x: CGFloat(p.viewport.x - p.sourceRegion.x * p.scale),
                       y: CGFloat(p.viewport.y - p.sourceRegion.y * p.scale))
        cg.scaleBy(x: CGFloat(p.scale), y: CGFloat(p.scale))
        image?.draw(in: CGRect(x: 0, y: 0, width: CGFloat(skin.designSize.width), height: CGFloat(skin.designSize.height)))
        panelColor.setFill()
        cg.fill(skin.lcdPanelRegion.cgRect)
        let dots = skin.lcdContentRegion.cgRect
        let cellW = dots.width / CGFloat(lcd.logicalColumns), cellH = dots.height / CGFloat(lcd.logicalRows)
        for row in 0..<Int(lcd.dotRows) {
            for column in 0..<Int(lcd.dotColumns) {
                let on = lcd.isDotOn(column: Int32(column), row: Int32(row))
                (on ? activeColor : activeColor.withAlphaComponent(31/255)).setFill()
                cg.fill(CGRect(x: dots.minX + CGFloat(lcd.logicalX(column: Int32(column))) * cellW + cellW * 0.1,
                               y: dots.minY + CGFloat(lcd.logicalY(row: Int32(row))) * cellH + cellH * 0.1,
                               width: cellW * 0.8, height: cellH * 0.8))
            }
        }
        let angleNames = skin.id == "pc1261-default" ? [] : ["DE", "G", "RAD"]
        for region in skin.statusRegions where !angleNames.contains(region.symbol.name) {
            let on = lcd.enabled && lcd.symbols.contains(region.symbol)
            if region.style == .rectangle {
                if on { activeColor.setFill(); cg.fill(region.bounds.cgRect) }
                continue
            }
            if region.symbol == .s {
                let rect = region.bounds.cgRect
                let side = min(rect.width, rect.height)
                let square = CGRect(x: rect.minX, y: rect.midY - side / 2, width: side, height: side)
                (on ? activeColor : activeColor.withAlphaComponent(31/255)).setFill()
                cg.fill(square)
                drawFittedText(NSAttributedString(string: "S", attributes: [
                    .font: UIFont.systemFont(ofSize: 20, weight: .semibold),
                    .foregroundColor: panelColor]), in: square.insetBy(dx: side * 0.04, dy: side * 0.04), centered: true)
                continue
            }
            drawLabel(region.symbol == .kana ? "カナ" : Self.symbolLabel(region.symbol), in: region.bounds.cgRect, on: on, alignEnd: region.symbol == .shift && skin.id != "pc1261-default")
        }
        let angleRegions = angleNames.compactMap { name in skin.statusRegions.first { $0.symbol.name == name } }
        if let first = angleRegions.first {
            let text = NSMutableAttributedString(string: "")
            var bounds = first.bounds.cgRect
            for region in angleRegions {
                bounds = bounds.union(region.bounds.cgRect)
                let on = lcd.enabled && lcd.symbols.contains(region.symbol)
                text.append(NSAttributedString(string: region.symbol.name, attributes: [
                    .font: UIFont.systemFont(ofSize: 20, weight: .semibold),
                    .foregroundColor: on ? activeColor : activeColor.withAlphaComponent(31/255)]))
            }
            // Adjacent angle segments form one word, without font-dependent gaps between regions.
            drawFittedText(text, in: bounds, centered: true)
        }
        if let modeBounds = skin.operatingModeRegion {
            drawLabel(operatingMode, in: modeBounds.cgRect, on: true)
        }
        cg.restoreGState()
    }

    static func symbolLabel(_ symbol: DisplaySymbol) -> String {
        switch symbol {
        case .reserve: return "RSV"
        case .hiragana: return "平"
        case .katakana: return "片"
        case .small: return "SML"
        case .kanaSmall: return "小"
        case .memory: return "M"
        case .parentheses: return "( )"
        case .error: return "E"
        case .battery: return "BATT"
        case .unlabelled: return "無名シンボル"
        default: return symbol.name
        }
    }

    /// Skin glyphs fit fixed design rectangles; Dynamic Type affects controls, not LCD geometry.
    private func drawLabel(_ text: String, in rect: CGRect, on: Bool, alignEnd: Bool = false) {
        let attributed = NSAttributedString(string: text, attributes: [
            .font: UIFont.systemFont(ofSize: 20, weight: .semibold),
            .foregroundColor: on ? activeColor : activeColor.withAlphaComponent(31/255)])
        drawFittedText(attributed, in: rect, alignEnd: alignEnd)
    }

    private func drawFittedText(_ text: NSAttributedString, in rect: CGRect,
                                alignEnd: Bool = false, centered: Bool = false) {
        let size = text.size()
        let scale = min(rect.width / max(size.width, 1), rect.height / max(size.height, 1))
        guard let cg = UIGraphicsGetCurrentContext() else { return }
        cg.saveGState()
        let offset = alignEnd ? rect.width - size.width * scale : (centered ? (rect.width - size.width * scale) / 2 : 0)
        cg.translateBy(x: rect.minX + offset,
                       y: rect.minY + (rect.height - size.height * scale) / 2)
        cg.scaleBy(x: scale, y: scale)
        text.draw(at: .zero)
        cg.restoreGState()
    }

    private func updateHighlights() {
        for key in skin.keyRegions {
            guard let overlay = highlights[key.id] else { continue }
            let target: Float = mode == .fullDevice && pressedKeys.contains(key.key.name) ? 0.28 : 0
            CATransaction.begin(); CATransaction.setDisableActions(true)
            overlay.path = UIBezierPath(rect: screenRect(key.bounds)).cgPath
            overlay.isHidden = mode == .controllerDisplay
            let previous = overlay.presentation()?.opacity ?? overlay.opacity
            if overlay.opacity != target {
                overlay.opacity = target
                let animation = CABasicAnimation(keyPath: "opacity")
                animation.fromValue = previous; animation.toValue = target
                animation.duration = target > 0 ? 0.035 : 0.12
                overlay.add(animation, forKey: "press")
            }
            CATransaction.commit()
        }
    }

    private func rebuildAccessibility() {
        guard let p = router.placement else { return }
        var elements: [UIAccessibilityElement] = []
        keyElements.removeAll(); symbolElements.removeAll()
        let display = UIAccessibilityElement(accessibilityContainer: self)
        display.accessibilityTraits = .staticText
        display.accessibilityLabel = "\(machine.displayName) \(machine.characterColumns)桁×\(machine.characterRows)行LCD"
        display.accessibilityIdentifier = "lcd"
        display.accessibilityFrameInContainerSpace = screenRect(skin.lcdContentRegion)
        displayElement = display
        elements.append(display)
        for region in skin.statusRegions {
            let element = UIAccessibilityElement(accessibilityContainer: self)
            element.accessibilityTraits = .staticText
            element.accessibilityLabel = region.symbol == .error && region.style == .rectangle ? "ERROR" : Self.symbolLabel(region.symbol)
            element.accessibilityIdentifier = "symbol_\(region.symbol.name)"
            element.accessibilityFrameInContainerSpace = screenRect(region.bounds)
            symbolElements[region.symbol.name] = element
            elements.append(element)
        }
        if let region = skin.operatingModeRegion {
            let element = UIAccessibilityElement(accessibilityContainer: self)
            element.accessibilityTraits = .staticText
            element.accessibilityIdentifier = "operatingMode"
            element.accessibilityFrameInContainerSpace = screenRect(region)
            modeElement = element; elements.append(element)
        }
        if p.mode != .controllerDisplay {
            for key in skin.keyRegions {
                let element = SkinKeyAccessibility(accessibilityContainer: self)
                element.accessibilityTraits = .button
                element.accessibilityLabel = key.id == "SHIFT_LEFT" ? "SHIFT（左）" : key.id == "SHIFT_RIGHT" ? "SHIFT（右）" : key.key.name.replacingOccurrences(of: "NUM_", with: "")
                element.accessibilityIdentifier = "key_\(key.id)"
                element.accessibilityFrameInContainerSpace = screenRect(key.bounds)
                element.activate = { [weak self] in
                    guard let self, self.router.enabled else { return false }
                    let owner = "accessibility:\(UUID().uuidString)"
                    guard self.router.onPress(key.key.name, owner) else { return false }
                    // Give the running ROM a frame to scan this key, then release its own token.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in self?.router.onRelease(owner) }
                    return true
                }
                keyElements[key.id] = element; elements.append(element)
            }
        }
        accessibilityElements = elements
        updateAccessibilityValues()
    }

    private func updateAccessibilityValues() {
        displayElement?.accessibilityValue = lcdText
        modeElement?.accessibilityLabel = operatingMode
        for key in skin.keyRegions {
            guard let element = keyElements[key.id] else { continue }
            element.accessibilityValue = pressedKeys.contains(key.key.name) ? "押下中" : "解放"
        }
        for region in skin.statusRegions {
            symbolElements[region.symbol.name]?.accessibilityValue =
                lcd?.enabled == true && lcd?.symbols.contains(region.symbol) == true ? "点灯" : "消灯"
        }
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            let owner = "touch:\(UUID().uuidString)"
            touchOwners[ObjectIdentifier(touch)] = owner
            router.begin(owner: owner, point: touch.location(in: self))
        }
    }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches {
            if let owner = touchOwners[ObjectIdentifier(touch)] { router.move(owner: owner, point: touch.location(in: self)) }
        }
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { finish(touches) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { finish(touches) }
    private func finish(_ touches: Set<UITouch>) {
        for touch in touches {
            if let owner = touchOwners.removeValue(forKey: ObjectIdentifier(touch)) { router.end(owner: owner) }
        }
    }
}

// UIKit reports completion of the parent sheet's presentation before opening its picker.
private struct PanelAppearance: UIViewControllerRepresentable {
    let appeared: () -> Void
    func makeUIViewController(context: Context) -> Controller { Controller(appeared: appeared) }
    func updateUIViewController(_ controller: Controller, context: Context) {}
    final class Controller: UIViewController {
        private let appeared: () -> Void
        private var delivered = false
        init(appeared: @escaping () -> Void) { self.appeared = appeared; super.init(nibName: nil, bundle: nil) }
        required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            guard !delivered else { return }
            delivered = true
            DispatchQueue.main.async { [weak self] in self?.appeared() }
        }
    }
}

private struct HomeNativeMenu: View {
    let isBusy: Bool
    let openRom: () -> Void
    let openPlayback: (String) -> Void
    let openController: () -> Void
    let openInformation: (String) -> Void

    var body: some View {
        Menu {
            Menu("設定") {
                Button("ROM管理", action: openRom)
                Button("CPU速度") { openPlayback("CPU速度") }
                Button("サウンド") { openPlayback("サウンド") }
                Button("コントローラ設定", action: openController)
            }
            Menu("ヘルプ・情報") {
                ForEach(["Playerとは", "Studioについて", "プライバシーポリシー", "バージョン・ライセンス"], id: \.self) { title in
                    Button(title) { openInformation(title) }
                }
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 20, weight: .semibold))
                .symbolRenderingMode(.monochrome)
                .foregroundStyle(.primary)
                .frame(width: 44, height: 44)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("メニュー")
        .accessibilityIdentifier("homeMenu")
        .disabled(isBusy)
    }
}
