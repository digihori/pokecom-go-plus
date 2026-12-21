import GameController
import SwiftUI
import UIKit
import PgpPlayer

struct IosControllerDevice: Identifiable {
    let id: String
    let name: String
    let available: Set<String>
}

/// OS adapters own no Session threads. GameController delivers on main; all facade calls stay here.
@MainActor
final class IosPlayerInput: ObservableObject {
    @Published private(set) var devices: [IosControllerDevice] = []
    @Published private(set) var selectedId: String?
    @Published private(set) var pressed: Set<String> = []
    @Published private(set) var keyboardConnected = false
    @Published private(set) var enabled: Bool
    @Published private(set) var bindings: [String: String]
    let buttons = AppleInputCatalog.shared.buttons
    let keys = AppleInputCatalog.shared.keys
    @Published private(set) var allowedKeys = AppleInputCatalog.shared.keys
    private let defaults: UserDefaults?
    private let selection = AppleGamepadSelection()
    private let sticks = AppleGamepadAxes()
    private var controllers: [String: GCController] = [:]
    private var keyboard: GCKeyboard?
    private var observers: [NSObjectProtocol] = []
    private var player: ApplePlayerFacade?
    private(set) var receiving = false
    private var epoch = -1
    private var downCodes: Set<Int> = []
    private let observeSystem: Bool
    var onInput: (() -> Void)?

    init(defaults: UserDefaults? = nil, observeSystem: Bool = false) {
        self.defaults = defaults; self.observeSystem = observeSystem
        enabled = defaults?.string(forKey: "controller.enabled") == "true"
        let stored = defaults?.dictionary(forKey: "controller.bindings") as? [String: String] ?? [:]
        bindings = AppleInputCatalog.shared.normalizedBindings(buttons: Array(stored.keys), keys: Array(stored.keys).map { stored[$0]! })
        if observeSystem {
            for name in [Notification.Name.GCControllerDidConnect, .GCControllerDidDisconnect,
                         .GCKeyboardDidConnect, .GCKeyboardDidDisconnect] {
                observers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                    MainActor.assumeIsolated { self?.refreshSystem() }
                })
            }
            refreshSystem()
        }
    }

    func configure(player: ApplePlayerFacade?, receiving: Bool, epoch: Int) {
        let changed = self.player !== player || self.receiving != receiving || self.epoch != epoch
        if changed {
            self.player?.releaseAllKeys()
            player?.releaseAllKeys()
            // A held key on focus return is a repeat, never a fresh press.
            baseline()
        }
        let nextKeys = player?.machine.keys ?? keys
        if allowedKeys != nextKeys { allowedKeys = nextKeys }
        self.player = player; self.receiving = receiving; self.epoch = epoch
        apply()
    }

    private func baseline() {
        downCodes.formUnion(currentKeyboardCodes())
        let current = selectedId.flatMap { controllers[$0] }.map { buttonsDown($0) } ?? []
        if current != pressed { pressed = current }
    }
    private func apply() {
        player?.configureExternalInput(receiving: receiving, enabled: enabled, selectedId: selectedId,
                                      buttons: buttons, keyNames: buttons.map { bindings[$0] ?? "" })
        player?.updateGamepad(id: selectedId, buttons: Array(pressed))
    }
    func setEnabled(_ value: Bool) { enabled = value; save() }
    func bind(_ button: String, to key: String?) {
        guard buttons.contains(button) else { return }
        bindings[button] = key
        bindings = AppleInputCatalog.shared.normalizedBindings(buttons: buttons, keys: buttons.map { bindings[$0] ?? "" })
        save()
    }
    private func save() {
        defaults?.set(enabled ? "true" : "false", forKey: "controller.enabled")
        defaults?.set(bindings, forKey: "controller.bindings")
        player?.releaseAllKeys()
        baseline()
        apply(); onInput?()
    }
    func select(_ id: String) {
        guard devices.contains(where: { $0.id == id }), selectedId != id else { return }
        selectedId = selection.update(ids: devices.map(\.id), requestedId: id)
        sticks.reset()
        player?.releaseAllKeys()
        pressed = selectedId.flatMap { controllers[$0] }.map { buttonsDown($0) } ?? []
        apply(); onInput?()
    }
    var selectedDevice: IosControllerDevice? { devices.first { $0.id == selectedId } }
    func available(_ button: String) -> Bool {
        let key = bindings[button] ?? ""
        return (key.isEmpty || allowedKeys.contains(key)) && (selectedDevice?.available.contains(button) ?? devices.isEmpty)
    }

    private func refreshSystem() {
        attachControllers(GCController.controllers())
        let current = GCKeyboard.coalesced
        if keyboard !== current {
            keyboard?.keyboardInput?.keyChangedHandler = nil
            player?.disconnectKeyboard()
            downCodes.removeAll()
            keyboard = current
            keyboardConnected = current != nil
            current?.handlerQueue = .main
            downCodes.formUnion(currentKeyboardCodes())
            current?.keyboardInput?.keyChangedHandler = { [weak self, weak current] _, _, code, down in
                guard let self, let current, self.keyboard === current else { return }
                self.keyEvent(code: code.rawValue, down: down)
            }
            onInput?()
        }
    }

    /// Also accepts independent GameController snapshots in tests; no synthetic controller enters production enumeration.
    func attachControllers(_ values: [GCController]) {
        for controller in controllers.values { controller.extendedGamepad?.valueChangedHandler = nil }
        let next = Dictionary(uniqueKeysWithValues: values.map { (Self.id($0), $0) })
        controllers = next
        let list = values.map { IosControllerDevice(id: Self.id($0), name: $0.vendorName ?? "GameController", available: $0.extendedGamepad == nil ? [] : Set(buttons)) }
        let previous = selectedId
        devices = list
        selectedId = selection.update(ids: list.map(\.id), requestedId: nil)
        if previous != selectedId {
            sticks.reset()
            player?.releaseAllKeys()
        }
        pressed = selectedId.flatMap { next[$0] }.map { buttonsDown($0) } ?? []
        for controller in values {
            controller.handlerQueue = .main
            controller.extendedGamepad?.valueChangedHandler = { [weak self, weak controller] _, _ in
                guard let self, let controller, self.controllers[Self.id(controller)] === controller else { return }
                self.controllerChanged(controller)
            }
        }
        apply(); onInput?()
    }
    private static func id(_ controller: GCController) -> String { String(describing: ObjectIdentifier(controller)) }
    private func buttonsDown(_ controller: GCController) -> Set<String> {
        guard let pad = controller.extendedGamepad else { return [] }
        let values: [(String, GCControllerButtonInput)] = [
            ("UP", pad.dpad.up), ("DOWN", pad.dpad.down), ("LEFT", pad.dpad.left), ("RIGHT", pad.dpad.right),
            ("SOUTH", pad.buttonA), ("EAST", pad.buttonB), ("WEST", pad.buttonX), ("NORTH", pad.buttonY),
            ("L1", pad.leftShoulder), ("R1", pad.rightShoulder)]
        let directions = sticks.update(
            leftX: pad.leftThumbstick.xAxis.value, leftY: -pad.leftThumbstick.yAxis.value,
            rightX: pad.rightThumbstick.xAxis.value, rightY: -pad.rightThumbstick.yAxis.value,
            leftTrigger: pad.leftTrigger.value, rightTrigger: pad.rightTrigger.value)
        return Set(values.filter { $0.1.isPressed }.map { $0.0 }).union(directions)
    }
    func controllerChanged(_ controller: GCController) {
        guard Self.id(controller) == selectedId else { return }
        let next = buttonsDown(controller)
        if next != pressed { pressed = next; apply(); onInput?() }
    }
    private func currentKeyboardCodes() -> Set<Int> {
        guard let input = keyboard?.keyboardInput else { return [] }
        return Set((0...231).filter { input.button(forKeyCode: GCKeyCode(rawValue: $0))?.isPressed == true })
    }
    func keyEvent(code: Int, down: Bool) {
        let repeated = downCodes.contains(code)
        if down { downCodes.insert(code) } else { downCodes.remove(code) }
        let systemModifiers: Set<Int> = [226, 227, 230, 231] // Option/Command retain system shortcut behavior.
        if down && systemModifiers.contains(code) { player?.releaseAllKeys() }
        if !down || downCodes.isDisjoint(with: systemModifiers) {
            _ = player?.physicalKey(code: Int32(code), down: down, repeated: repeated)
        }
        onInput?()
    }
    func keyboardDisconnected() {
        player?.disconnectKeyboard(); downCodes.removeAll(); keyboardConnected = false; onInput?()
    }
    deinit {
        for observer in observers { NotificationCenter.default.removeObserver(observer) }
        for controller in controllers.values { controller.extendedGamepad?.valueChangedHandler = nil }
        keyboard?.keyboardInput?.keyChangedHandler = nil
    }
}

/// No UIKeyInput/text/IME interface: this responder prevents mapped keys from navigating Player buttons.
struct PhysicalKeyboardShield: UIViewRepresentable {
    @ObservedObject var host: PlayerHost
    func makeUIView(context: Context) -> KeyShieldView { KeyShieldView() }
    func updateUIView(_ view: KeyShieldView, context: Context) {
        view.receiving = host.externalInputReceiving
        view.mappedKey = { [weak host] in host?.mappedPhysicalKey($0) }
        view.onFocus = { [weak host] in host?.setInputFocus($0) }
        view.onCancel = { [weak host] in host?.releaseAllKeys() }
        if view.receiving && view.window != nil && !view.isFirstResponder { view.becomeFirstResponder() }
        else if !view.receiving && view.isFirstResponder { view.resignFirstResponder() }
    }
}
class KeyShieldView: UIView {
    var receiving = false
    var onPhysicalKey: ((UIKey, Bool) -> Bool)?
    var mappedKey: (Int32) -> String? = { AppleInputCatalog.shared.keyForCode(code: $0) }
    var onKeyCommand: ((String) -> Void)?

    override var keyCommands: [UIKeyCommand]? {
        guard receiving, onKeyCommand != nil else { return super.keyCommands }
        let enter = UIKeyCommand(input: "\r", modifierFlags: [], action: #selector(deliverKeyCommand(_:)))
        let escape = UIKeyCommand(input: UIKeyCommand.inputEscape, modifierFlags: [], action: #selector(deliverKeyCommand(_:)))
        for command in [enter, escape] { command.wantsPriorityOverSystemBehavior = true }
        return [enter, escape]
    }

    @objc private func deliverKeyCommand(_ command: UIKeyCommand) {
        if receiving, let input = command.input { onKeyCommand?(input) }
    }

    var onFocus: ((Bool) -> Void)?
    var onCancel: (() -> Void)?
    private var tokens: [NSObjectProtocol] = []
    override var canBecomeFirstResponder: Bool { receiving }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        for token in tokens { NotificationCenter.default.removeObserver(token) }
        tokens.removeAll()
        reportWindowFocus()
        guard let window else { return }
        for name in [UIWindow.didBecomeKeyNotification, UIWindow.didResignKeyNotification] {
            tokens.append(NotificationCenter.default.addObserver(forName: name, object: window, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.reportWindowFocus() }
            })
        }
        if receiving { becomeFirstResponder() }
    }
    private func reportWindowFocus() {
        // Attaching/removing this view can happen inside SwiftUI's update transaction.
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.onFocus?(self.window?.isKeyWindow ?? false)
        }
    }
    override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent?) { forwardUnmapped(presses, event, began: true) }
    override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent?) { forwardUnmapped(presses, event, began: false) }
    override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent?) {
        DispatchQueue.main.async { [weak self] in self?.onCancel?() }
        super.pressesCancelled(presses, with: event)
    }
    private func forwardUnmapped(_ presses: Set<UIPress>, _ event: UIPressesEvent?, began: Bool) {
        let unmapped = Set(presses.filter { press in
            guard receiving, let key = press.key else { return true }
            if !began, let onPhysicalKey { return !onPhysicalKey(key, false) }
            guard key.modifierFlags.intersection([.command, .alternate]).isEmpty else { return true }
            if let onPhysicalKey { return !onPhysicalKey(key, true) }
            return mappedKey(Int32(key.keyCode.rawValue)) == nil
        })
        guard !unmapped.isEmpty else { return }
        if began { super.pressesBegan(unmapped, with: event) } else { super.pressesEnded(unmapped, with: event) }
    }
    deinit { for token in tokens { NotificationCenter.default.removeObserver(token) } }
}

/// Accepts UIKit text-input commands without showing an on-screen keyboard.
final class TrialKeyCaptureView: KeyShieldView, UIKeyInput {
    private let emptyInputView = UIView(frame: .zero)
    override var inputView: UIView? { emptyInputView }
    var hasText: Bool { true }

    func insertText(_ text: String) {
        guard receiving else { return }
        for character in text { onKeyCommand?(String(character)) }
    }

    func deleteBackward() {
        if receiving { onKeyCommand?("\u{8}") }
    }
}

/// Native menu lifecycle, including dismissal without an action, gates external input exactly once.
final class InputMenuButton: UIButton {
    var onOpen: ((Bool) -> Void)?
    var showing = false
    override func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willDisplayMenuFor configuration: UIContextMenuConfiguration, animator: UIContextMenuInteractionAnimating?) {
        super.contextMenuInteraction(interaction, willDisplayMenuFor: configuration, animator: animator)
        showing = true; onOpen?(true)
    }
    override func contextMenuInteraction(_ interaction: UIContextMenuInteraction, willEndFor configuration: UIContextMenuConfiguration, animator: UIContextMenuInteractionAnimating?) {
        super.contextMenuInteraction(interaction, willEndFor: configuration, animator: animator)
        let finish = { [weak self] in self?.showing = false; self?.onOpen?(false) }
        if let animator { animator.addCompletion(finish) } else { finish() }
    }
}
struct PlayerNativeMenu: UIViewRepresentable {
    @ObservedObject var host: PlayerHost
    func makeUIView(context: Context) -> InputMenuButton {
        let button = InputMenuButton(type: .system)
        button.setImage(UIImage(systemName: "ellipsis"), for: .normal)
        button.tintColor = .white
        button.accessibilityLabel = playerText.menu; button.accessibilityIdentifier = "playerMenu"
        button.showsMenuAsPrimaryAction = true
        button.onOpen = { [weak host] in host?.setInputMenuOpen($0) }
        return button
    }
    func updateUIView(_ view: InputMenuButton, context: Context) {
        guard !view.showing else { return }
        func action(_ title: String, enabled: Bool = true, _ perform: @escaping () -> Void) -> UIAction {
            UIAction(title: title, attributes: enabled ? [] : .disabled) { _ in perform() }
        }
        let controls: [UIMenuElement] = [
            UIMenu(title: playerText.controls, children: [
                action(playerText.runAction, enabled: host.status.runState == "PAUSED", host.run),
                action(playerText.pauseAction, enabled: host.status.runState == "RUNNING", host.pause),
                action(playerText.resetAction, host.reset)]),
            UIMenu(title: playerText.programs, children: [action(playerText.load) { host.openProgram(save: false) }, action(playerText.saveBasic) { host.openProgram(save: true) }, action(playerText.saveMachineCode) { host.openProgram(save: true, basic: false) }]),
            UIMenu(title: playerText.display, children: [
                UIAction(title: playerText.fullScreen, state: host.fullScreen ? .on : .off) { [weak host] _ in
                    host?.toggleFullScreen()
                },
                UIAction(title: playerText.enlarge, state: host.isControllerDisplay ? .on : .off) { [weak host] _ in
                    host?.togglePresentation()
                }]),
            action(playerText.home, host.returnHome)]
        let modes: [UIMenuElement] = host.operatingModes.isEmpty ? [] : [UIMenu(title: playerText.mode, children: host.operatingModes.map { mode in action(mode) { host.setOperatingMode(mode) } })]
        view.menu = UIMenu(children: Array(controls.prefix(2)) + modes + Array(controls.dropFirst(2)))
    }
}

struct ControllerSettingsPanel: View {
    @ObservedObject var input: IosPlayerInput
    @Environment(\.dismiss) private var dismiss
    @State private var editing: String?
    var body: some View {
        NavigationStack {
            Form {
                Toggle(playerText.enableController, isOn: Binding(get: { input.enabled }, set: input.setEnabled))
                    .accessibilityIdentifier("controllerEnabled")
                Text(playerText.controllerHelp)
                if input.devices.isEmpty { Text(playerText.noController) }
                else {
                    Picker(playerText.chooseController, selection: Binding(get: { input.selectedId ?? "" }, set: input.select)) {
                        if input.selectedId == nil { Text(playerText.selectDevice).tag("") }
                        ForEach(input.devices) { Text($0.name).tag($0.id) }
                    }
                    if input.selectedDevice?.available.isEmpty == true { Text(playerText.unsupportedController) }
                }
                ScrollView(.horizontal) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 40).fill(Color.secondary.opacity(0.12)).frame(width: 360, height: 230)
                        ForEach(input.buttons, id: \.self) { button in
                            let point = position(button)
                            Button { editing = button } label: {
                                VStack(spacing: 2) {
                                    Text(playerText.controllerButton(name: button, label: AppleInputCatalog.shared.buttonLabel(name: button))).font(.caption.bold())
                                    Text(input.bindings[button].map { AppleInputCatalog.shared.keyLabel(name: $0) } ?? playerText.unassigned).font(.caption)
                                    if !input.available(button) { Text(playerText.unavailable).font(.caption2) }
                                }.lineLimit(1).minimumScaleFactor(0.7).frame(width: 64, height: 52)
                                    .background(input.pressed.contains(button) ? Color.green.opacity(0.5) : Color.secondary.opacity(0.15))
                                    .clipShape(RoundedRectangle(cornerRadius: 8))
                            }.buttonStyle(.plain).position(x: point.x, y: point.y)
                                .accessibilityIdentifier("binding_" + button)
                        }
                    }.frame(width: 360, height: 322, alignment: .top)
                }
                Text(playerText.sticksHelp)
                Text(input.keyboardConnected ? playerText.keyboardConnected : playerText.keyboardDisconnected)
                Text(playerText.keyboardHelp)
            }.navigationTitle(playerText.controllerSettings).navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button(playerText.back) { dismiss() } } }
                .sheet(isPresented: Binding(get: { editing != nil }, set: { if !$0 { editing = nil } })) {
                    NavigationStack {
                        List {
                            Button(playerText.unassigned) { if let editing { input.bind(editing, to: nil) }; editing = nil }
                            ForEach(input.keys, id: \.self) { key in
                                Button(AppleInputCatalog.shared.keyLabel(name: key)) { if let editing { input.bind(editing, to: key) }; editing = nil }
                                    .accessibilityIdentifier("assign_" + key)
                            }
                        }.navigationTitle(playerText.assignedKey).navigationBarTitleDisplayMode(.inline)
                            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(playerText.back) { editing = nil } } }
                    }
                }
        }
    }
    private func position(_ button: String) -> CGPoint {
        switch button {
        case "UP": return CGPoint(x: 95, y: 100)
        case "DOWN": return CGPoint(x: 95, y: 206)
        case "LEFT": return CGPoint(x: 44, y: 153)
        case "RIGHT": return CGPoint(x: 146, y: 153)
        case "NORTH": return CGPoint(x: 265, y: 100)
        case "SOUTH": return CGPoint(x: 265, y: 206)
        case "WEST": return CGPoint(x: 214, y: 153)
        case "EAST": return CGPoint(x: 316, y: 153)
        case "L2": return CGPoint(x: 45, y: 36)
        case "L1": return CGPoint(x: 135, y: 36)
        case "R1": return CGPoint(x: 225, y: 36)
        case "RIGHT_STICK_UP": return CGPoint(x: 45, y: 282)
        case "RIGHT_STICK_DOWN": return CGPoint(x: 135, y: 282)
        case "RIGHT_STICK_LEFT": return CGPoint(x: 225, y: 282)
        case "RIGHT_STICK_RIGHT": return CGPoint(x: 315, y: 282)
        default: return CGPoint(x: 315, y: 36)
        }
    }
}
