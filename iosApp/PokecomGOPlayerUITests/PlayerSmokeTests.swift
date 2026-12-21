import XCTest

final class PlayerSmokeTests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testPc1245TrialPrintsHelloWithScreenKeys() {
        let app = launchProbe("--navigation-probe", home: true)
        let trial = app.buttons["pc1245Trial"]
        XCTAssertTrue(trial.waitForExistence(timeout: 10))
        trial.tap()
        let lcd = app.staticTexts["lcd"]
        XCTAssertTrue(lcd.waitForExistence(timeout: 10))
        for key in ["P", "R", "I", "N", "T", "SPACE", "SHIFT", "W",
                    "H", "E", "L", "L", "O", "SHIFT", "W", "ENTER"] {
            app.buttons["key_" + key].tap()
        }
        XCTAssertEqual(lcd.value as? String, "HELLO")
        app.buttons["ホームへ戻る"].tap()
        XCTAssertTrue(trial.waitForExistence(timeout: 10))
        trial.tap()
        XCTAssertNotEqual(lcd.value as? String, "HELLO")
    }

    func testPc1245TrialAcceptsExternalKeyboard() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["pc1245Trial"].tap()
        let lcd = app.staticTexts["lcd"]
        XCTAssertTrue(lcd.waitForExistence(timeout: 10))
        for key in ["p", "r", "i", "n", "t", " "] { app.typeKey(key, modifierFlags: []) }
        app.typeKey("'", modifierFlags: .shift)
        for key in ["h", "i"] { app.typeKey(key, modifierFlags: []) }
        app.typeKey("'", modifierFlags: .shift)
        XCTAssertEqual(lcd.value as? String, "PRINT \"HI\"")
        app.buttons["key_ENTER"].tap()
        XCTAssertEqual(lcd.value as? String, "HI")
    }

    func testPc1245TrialRepeatsHeldScreenKeys() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["pc1245Trial"].tap()
        let key = app.buttons["key_NUM_1"]
        let lcd = app.staticTexts["lcd"]
        XCTAssertTrue(key.waitForExistence(timeout: 10))
        key.press(forDuration: 0.85)
        let text = lcd.value as? String ?? ""
        XCTAssertGreaterThanOrEqual(text.count, 2)
        XCTAssertTrue(text.allSatisfy { $0 == "1" })
        let changed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value != %@", text), object: lcd)
        changed.isInverted = true
        XCTAssertEqual(XCTWaiter.wait(for: [changed], timeout: 0.4), .completed)
    }

    func testPc1245TrialEditsInProAndExecutesInRun() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["pc1245Trial"].tap()
        let mode = app.buttons["trialOperatingMode"]
        let home = app.buttons["ホームへ戻る"]
        let lcd = app.staticTexts["lcd"]
        XCTAssertTrue(mode.waitForExistence(timeout: 10))
        XCTAssertTrue(home.exists)
        XCTAssertLessThan(mode.frame.maxX, home.frame.minX)
        XCTAssertEqual(mode.label, "RUN")
        mode.tap()
        XCTAssertEqual(mode.label, "PRO")

        func enter(_ keys: [String]) {
            for key in keys { app.buttons["key_" + key].tap() }
            app.buttons["key_ENTER"].tap()
        }
        enter(["NUM_1", "NUM_0", "I", "N", "P", "U", "T", "SPACE", "A"])
        enter(["NUM_2", "NUM_0", "P", "R", "I", "N", "T", "SPACE", "A"])
        enter(["L", "I", "S", "T"])
        XCTAssertEqual(lcd.value as? String, "10:INPUT A")
        app.buttons["key_DOWN"].tap()
        XCTAssertEqual(lcd.value as? String, "20:PRINT A")
        mode.tap()
        XCTAssertEqual(mode.label, "RUN")
        enter(["R", "U", "N"])
        let waiting = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", "?"), object: lcd)
        XCTAssertEqual(XCTWaiter.wait(for: [waiting], timeout: 5), .completed)
        enter(["NUM_9"])
        let printed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", "9"), object: lcd)
        XCTAssertEqual(XCTWaiter.wait(for: [printed], timeout: 5), .completed)
    }

    func testPc1245TrialCallReturnsAndBreakStopsLoop() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["pc1245Trial"].tap()
        let lcd = app.staticTexts["lcd"]
        XCTAssertTrue(lcd.waitForExistence(timeout: 10))

        func command(_ text: String) {
            let shifted: [Character: String] = ["&": "Y", ",": "O", "(": "NUM_1", ")": "NUM_2"]
            for character in text {
                if let key = shifted[character] {
                    app.buttons["key_SHIFT"].tap()
                    app.buttons["key_" + key].tap()
                } else {
                    let key = character.isNumber ? "NUM_" + String(character) : String(character)
                    app.buttons["key_" + key].tap()
                }
            }
            app.buttons["key_ENTER"].tap()
        }

        command("POKE&C500,55") // RTN
        command("CALL&C500")
        XCTAssertTrue(lcd.waitForExistence(timeout: 5))
        let returned = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", ">"), object: lcd)
        XCTAssertEqual(XCTWaiter.wait(for: [returned], timeout: 5), .completed)
        command("PRINTPEEK(&C500)")
        XCTAssertEqual(lcd.value as? String, "55")

        command("POKE&C500,45") // JRM -1
        command("POKE&C501,1")
        command("CALL&C500")
        XCTAssertEqual(lcd.value as? String, "RUNNING")
        app.buttons["key_BREAK"].tap()
        XCTAssertEqual(lcd.value as? String, "BREAK")
    }

    func testProgramSaveDisablesEmptyBasicAndAllowsSingleByteDump() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["playPC1245"].tap()
        playerAction(app, "プログラム", "BASICを保存")
        expectLabel(app.staticTexts["programError"], contains: "保存できるBASICプログラムがありません")
        XCTAssertFalse(app.buttons["exportProgram"].isEnabled)
        app.buttons["キャンセル"].tap()

        playerAction(app, "プログラム", "マシン語を保存")
        for key in ["C", "0", "0", "0", "C", "0", "0", "0"] { app.buttons["hex-" + key].tap() }
        XCTAssertTrue(app.buttons["dumpStart"].label.contains("C000"))
        XCTAssertTrue(app.buttons["dumpEnd"].label.contains("C000"))
        XCTAssertTrue(app.staticTexts["1 byte"].exists)
        XCTAssertTrue(app.buttons["exportProgram"].isEnabled)
        app.buttons["dumpStart"].tap()
        app.buttons["クリア"].tap()
        for key in ["C", "0", "0", "1"] { app.buttons["hex-" + key].tap() }
        XCTAssertFalse(app.buttons["exportProgram"].isEnabled)
    }

    func testMemorySaveShowsNameAndClosesAfterSuccessfulExport() throws {
        let app = launchProbe("--picker-probe")
        playerAction(app, "プログラム", "マシン語を保存")
        let name = app.textFields["programFileName"]
        XCTAssertTrue(name.waitForExistence(timeout: 5))
        XCTAssertEqual(name.value as? String, "pc-1245-program")
        for key in ["C", "5", "0", "0", "C", "5", "0", "F"] { app.buttons["hex-" + key].tap() }
        name.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5), app.debugDescription)
        name.typeText("Edited\n")
        let editedName = try XCTUnwrap(name.value as? String)
        XCTAssertTrue(editedName.contains("Edited"))
        app.buttons["exportProgram"].tap()
        saveLocalExport(app)
        XCTAssertTrue(app.buttons["runState"].waitForExistence(timeout: 10))
        let closed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.buttons["exportProgram"])
        XCTAssertEqual(XCTWaiter.wait(for: [closed], timeout: 10), .completed)
        playerAction(app, "プログラム", "マシン語を保存")
        XCTAssertTrue(app.buttons["dumpStart"].label.contains("C500"))
        XCTAssertTrue(app.buttons["dumpEnd"].label.contains("C50F"))
        app.buttons["キャンセル"].tap()
        playerAction(app, "プログラム", "ロード")
        let savedName = editedName + ".dmp"
        localFile(app, savedName).tap()
        expectLabel(app.alerts["ロード完了"].staticTexts[savedName + " をロードしました。"], contains: savedName)
    }

    func testMemorySaveHexPadRetainsRangeAndKeepsLandscape() {
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        XCUIDevice.shared.orientation = .landscapeLeft
        app.launch()
        app.buttons["playPC1245"].tap()
        playerAction(app, "プログラム", "マシン語を保存")
        XCTAssertTrue(app.buttons["dumpStart"].waitForExistence(timeout: 10))
        expectOrientation(app, portrait: false)
        XCTAssertEqual(app.keyboards.count, 0)
        for key in ["C", "5", "0", "0", "C", "5", "F", "F"] { app.buttons["hex-" + key].tap() }
        XCTAssertTrue(app.buttons["dumpStart"].label.contains("C500"))
        XCTAssertTrue(app.buttons["dumpEnd"].label.contains("C5FF"))
        XCTAssertTrue(app.buttons["exportProgram"].isEnabled)
        attachScreen("Memory save landscape with fixed actions")
        app.buttons["キャンセル"].tap()
        playerAction(app, "プログラム", "マシン語を保存")
        XCTAssertTrue(app.buttons["dumpStart"].label.contains("C500"))
        XCTAssertTrue(app.buttons["dumpEnd"].label.contains("C5FF"))
        app.buttons["dumpStart"].tap()
        app.buttons["クリア"].tap()
        app.buttons["dumpEnd"].tap()
        app.buttons["クリア"].tap()
        for key in ["C", "6", "F", "F", "C", "6", "0", "0"] { app.buttons["hex-" + key].tap() }
        XCTAssertTrue(app.buttons["dumpStart"].label.contains("C600"))
        XCTAssertTrue(app.buttons["dumpEnd"].label.contains("C6FF"))
        XCTAssertTrue(app.buttons["exportProgram"].isHittable)
        app.buttons["キャンセル"].tap()
    }

    func testHomePortraitTilesListPersistenceAndLandscapeOnlyPlayer() {
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        XCUIDevice.shared.orientation = .portrait
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        let card = app.descendants(matching: .any)["machineCard-pc-1245"].firstMatch
        XCTAssertTrue(card.buttons["pc1245Trial"].exists)
        expectOrientation(app, portrait: true)
        XCTAssertEqual(app.buttons["homeLayout-tiles"].value as? String, "選択中")
        let first = app.buttons["playPC1245"], second = app.buttons["play-pc-1251"]
        XCTAssertEqual(first.frame.midY, second.frame.midY, accuracy: 30)
        XCTAssertLessThan(first.frame.minX, second.frame.minX)
        attachScreen("Home portrait tiles")
        app.buttons["homeLayout-list"].tap()
        XCTAssertTrue(card.buttons["pc1245Trial"].exists)
        XCTAssertEqual(first.frame.minX, second.frame.minX, accuracy: 2)
        XCTAssertLessThan(first.frame.maxY, second.frame.minY)
        attachScreen("Home portrait list")
        app.terminate(); app.launch()
        XCTAssertTrue(app.buttons["homeLayout-list"].waitForExistence(timeout: 15))
        XCTAssertEqual(app.buttons["homeLayout-list"].value as? String, "選択中")
        for _ in 0..<2 {
            openRomManagement(app)
            expectOrientation(app, portrait: true)
            app.buttons["閉じる"].tap()
            XCTAssertTrue(app.buttons["homeMenu"].isHittable)
        }
        attachScreen("Home menu after ROM management light")
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["CPU速度"].tap()
        expectOrientation(app, portrait: true)
        app.buttons["戻る"].tap()
        app.buttons["playPC1245"].tap(); waitFor("PAUSED", in: app)
        // Opening ROM management deliberately preserves a paused entry intent.
        app.buttons["runState"].tap(); waitFor("RUNNING", in: app)
        expectOrientation(app, portrait: false)
        rotateAndSettle(.landscapeRight); expectOrientation(app, portrait: false)
        rotateAndSettle(.portrait); expectOrientation(app, portrait: false)
        playerAction(app, "プログラム", "BASICを保存")
        expectOrientation(app, portrait: true)
        attachScreen("Program panel portrait from landscape player")
        app.buttons["閉じる"].tap(); expectOrientation(app, portrait: false)
        home(app); expectOrientation(app, portrait: true)
        app.buttons["homeLayout-tiles"].tap()
        rotateAndSettle(.landscapeLeft); expectOrientation(app, portrait: false)
        XCTAssertLessThan(app.buttons["playPC1245"].frame.minX, app.buttons["play-pc-1251"].frame.minX)
        attachScreen("Home landscape tiles")
    }

    func testHomeScrollPositionSurvivesPlayerRoundTripInBothLayouts() {
        for layout in ["list", "tiles"] {
            let app = XCUIApplication()
            app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
            app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
            XCUIDevice.shared.orientation = .portrait
            app.launch()
            XCTAssertTrue(app.buttons["homeLayout-" + layout].waitForExistence(timeout: 15))
            app.buttons["homeLayout-" + layout].tap()
            let target = app.buttons["play-pc-1470u"]
            revealInMachineList(target, app: app)
            XCTAssertFalse(app.buttons["playPC1245"].isHittable)
            for attempt in 0..<2 {
                target.tap()
                if attempt == 0 {
                    XCTAssertTrue(app.alerts.buttons["切替"].waitForExistence(timeout: 5))
                    app.alerts.buttons["切替"].tap()
                }
                waitFor("RUNNING", in: app)
                expectOrientation(app, portrait: false)
                home(app)
                expectOrientation(app, portrait: true)
                let restored = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                    target.isHittable && !app.buttons["playPC1245"].isHittable
                }, object: nil)
                XCTAssertEqual(XCTWaiter.wait(for: [restored], timeout: 10), .completed, layout)
                attachScreen("Restored home " + layout + " " + String(attempt))
            }
            app.terminate()
        }
    }

    func testHomeMenuSurvivesRomManagementInDarkAppearance() {
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        XCUIDevice.shared.orientation = .portrait
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.descendants(matching: .any)["homeSetupGuide"].isHittable)
        for _ in 0..<3 {
            openRomManagement(app)
            app.buttons["閉じる"].tap()
            XCTAssertTrue(app.buttons["homeMenu"].isHittable)
        }
        attachScreen("Home menu after ROM management dark")
        app.buttons["homeMenu"].tap(); app.buttons["ヘルプ・情報"].tap(); app.buttons["Playerとは"].tap()
        expectOrientation(app, portrait: true)
        let guide = app.descendants(matching: .any)["helpSetupGuide"]
        XCTAssertTrue(guide.waitForExistence(timeout: 10))
        XCTAssertTrue(guide.isHittable)
        app.buttons["戻る"].tap()
    }

    private func expectOrientation(_ app: XCUIApplication, portrait: Bool) {
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            portrait ? app.frame.height > app.frame.width : app.frame.width > app.frame.height
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 10), .completed)
    }

    func testRunPauseResetRotationAndBackgroundReturn() {
        let app = launchProbe()
        waitFor("PAUSED", in: app)
        app.buttons["runState"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        app.buttons["pro"].tap()
        XCTAssertEqual(app.buttons["pro"].label, "PRO")
        XCTAssertEqual(app.staticTexts["symbol_PRO"].value as? String, "点灯")
        XCTAssertLessThan(app.staticTexts["symbol_RUN"].frame.minX, app.staticTexts["symbol_PRO"].frame.minX)
        playerAction(app, "エミュレータ操作", "リセット")
        waitFor("RUNNING", in: app)
        XCTAssertEqual(app.buttons["pro"].label, "RUN")
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        for orientation in [UIDeviceOrientation.landscapeRight, .landscapeLeft, .portrait] {
            rotateAndSettle(orientation)
            XCTAssertTrue(app.buttons["playerMenu"].isHittable)
            XCTAssertGreaterThan(app.frame.width, app.frame.height)
        }
        app.buttons["runState"].tap(); waitFor("RUNNING", in: app)
        XCUIDevice.shared.press(.home)
        let background = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            app.state == .runningBackground || app.state == .runningBackgroundSuspended
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [background], timeout: 10), .completed)
        app.activate()
        waitFor("PAUSED", in: app)
        app.buttons["key_BREAK"].press(forDuration: 0.3)
        XCTAssertEqual(app.buttons["key_BREAK"].value as? String, "解放")
        attachScreen("PC-1245 full device")
    }

    func testEnglishHomeHelp() {
        let app = launchProbe("--navigation-probe", home: true, language: "en")
        app.buttons["homeMenu"].tap()
        app.buttons["Help & information"].tap()
        app.buttons["About Player"].tap()
        XCTAssertTrue(app.buttons["Back"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Try the PC-1245 without a ROM"].waitForExistence(timeout: 5))
    }

    func testEnglishPlayerMenus() {
        let app = launchProbe(language: "en")
        playerAction(app, "Display", "Enlarge display")
        playerAction(app, "Display", "Enlarge display")
        app.buttons["playerMenu"].tap()
        app.buttons["Display"].tap()
        XCTAssertTrue(app.buttons["Full screen"].waitForExistence(timeout: 5))
    }

    func testFullScreenTitleGestures() {
        let app = launchProbe()
        let menu = app.buttons["playerMenu"]
        let lcd = app.staticTexts["lcd"]
        playerAction(app, "表示", "全画面表示")
        XCTAssertTrue(menu.waitForNonExistence(timeout: 6))
        let frame = lcd.frame
        lcd.tap()
        XCTAssertTrue(menu.waitForExistence(timeout: 2))
        XCTAssertEqual(lcd.frame, frame)
        XCTAssertTrue(menu.waitForNonExistence(timeout: 6))
        let top = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.07))
        top.press(forDuration: 0.05, thenDragTo: top.withOffset(CGVector(dx: 0, dy: 100)))
        XCTAssertTrue(menu.waitForExistence(timeout: 2))
        playerAction(app, "表示", "液晶を拡大")
        XCTAssertTrue(menu.waitForNonExistence(timeout: 6))
        lcd.tap()
        XCTAssertTrue(menu.waitForExistence(timeout: 2))
        playerAction(app, "表示", "全画面表示")
        playerAction(app, "表示", "液晶を拡大")
    }

    func testControllerDisplayKeepsLcdAndAvoidsNotchInBothDirections() {
        let app = launchProbe()
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 52)
        app.buttons["runState"].tap(); waitFor("RUNNING", in: app)
        let lit = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", "点灯"), object: app.staticTexts["symbol_SHIFT"])
        XCTAssertEqual(XCTWaiter.wait(for: [lit], timeout: 10), .completed)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        for orientation in [UIDeviceOrientation.landscapeRight, .landscapeLeft] {
            rotateAndSettle(orientation)
            playerAction(app, "表示", "液晶を拡大")
            let hidden = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count == 0
            }, object: nil)
            XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed)
            XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
            attachScreen("液晶を拡大")
            playerAction(app, "表示", "液晶を拡大")
            XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 52)
        }
    }

    func testLocalDocumentPickerSelectionCancelAndReturn() {
        let app = launchProbe("--picker-probe")
        home(app)
        openRomManagement(app)
        app.buttons["romImportManager"].tap()
        cancelPicker(app)
        XCTAssertTrue(app.staticTexts["romMessage"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["romMessage"].label.contains("キャンセル"))
        for name in ["picker-test.bas", "picker-test.dmp", "picker-invalid.pgrom", "picker-test.pgrom"] {
            app.buttons["romImportManager"].tap()
            let file = localFile(app, name)
            if name == "picker-test.bas" {
                XCUIDevice.shared.press(.home); app.activate()
                XCTAssertTrue(file.waitForExistence(timeout: 10))
            }
            file.tap()
            let message = app.staticTexts["romMessage"]
            XCTAssertTrue(message.waitForExistence(timeout: 10))
            expectLabel(message, contains: name == "picker-test.pgrom" ? "ROMを置換" : "取込みに失敗")
            if name == "picker-test.pgrom" { app.buttons["キャンセル"].tap() }
        }
        app.buttons["閉じる"].tap()
        app.buttons["playPC1245"].tap()
        waitFor("PAUSED", in: app)
    }

    func testHomeIntentProgramLoadSaveAndInformation() throws {
        let app = launchProbe("--navigation-probe", home: true)
        XCTAssertTrue(app.buttons["playPC1245"].exists)
        app.buttons["playPC1245"].tap(); waitFor("RUNNING", in: app)
        // Menus must also work with the CPU running, not just from explicit Pause.
        home(app)
        app.buttons["playPC1245"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        home(app)
        app.buttons["playPC1245"].tap(); waitFor("PAUSED", in: app)
        playerAction(app, "プログラム", "ロード")
        localFile(app, "picker-test.bas").tap()
        XCTAssertTrue(app.alerts["ロード完了"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.alerts["ロード完了"].staticTexts["picker-test.bas をロードしました。"].exists)
        XCTAssertFalse(app.buttons["ファイルを選択"].exists)
        attachScreen("Compact program load completion")
        app.alerts["ロード完了"].buttons["閉じる"].tap(); waitFor("RUNNING", in: app)
        playerAction(app, "プログラム", "BASICを保存")
        app.buttons["exportProgram"].tap()
        cancelPicker(app)
        expectLabel(app.staticTexts["programMessage"], contains: "セーブをキャンセル")
        app.buttons["閉じる"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        playerAction(app, "プログラム", "BASICを保存")
        let basicName = app.textFields["programFileName"]
        XCTAssertEqual(basicName.value as? String, "pc-1245-program")
        basicName.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        basicName.typeText("Edited\n")
        let editedBasicName = try XCTUnwrap(basicName.value as? String) + ".bas"
        XCTAssertTrue(editedBasicName.contains("Edited"))
        app.buttons["exportProgram"].tap()
        saveLocalExport(app)
        waitFor("PAUSED", in: app)
        XCTAssertFalse(app.buttons["exportProgram"].exists)
        playerAction(app, "プログラム", "ロード")
        localFile(app, editedBasicName).tap()
        XCTAssertTrue(app.alerts["ロード完了"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.alerts["ロード完了"].staticTexts[editedBasicName + " をロードしました。"].exists)
        XCTAssertFalse(app.buttons["ファイルを選択"].exists)
        app.alerts["ロード完了"].buttons["閉じる"].tap(); waitFor("RUNNING", in: app)
        playerAction(app, "プログラム", "ロード")
        localFile(app, "picker-test.dmp").tap()
        XCTAssertTrue(app.alerts["ロード完了"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.alerts["ロード完了"].staticTexts["picker-test.dmp をロードしました。"].exists)
        XCTAssertFalse(app.buttons["ファイルを選択"].exists)
        app.alerts["ロード完了"].buttons["閉じる"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        playerAction(app, "プログラム", "マシン語を保存")
        XCTAssertTrue(app.buttons["dumpStart"].exists)
        for key in ["C", "5", "0", "0", "C", "5", "F", "F"] { app.buttons["hex-" + key].tap() }
        app.buttons["exportProgram"].tap()
        saveLocalExport(app)
        waitFor("PAUSED", in: app)
        XCTAssertFalse(app.buttons["exportProgram"].exists)
        playerAction(app, "プログラム", "ロード")
        localFile(app, "pc-1245-program.dmp").tap()
        XCTAssertTrue(app.alerts["ロード完了"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.alerts["ロード完了"].staticTexts["pc-1245-program.dmp をロードしました。"].exists)
        XCTAssertFalse(app.buttons["ファイルを選択"].exists)
        app.alerts["ロード完了"].buttons["閉じる"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        home(app)
        for title in ["Playerとは", "Studioについて", "プライバシーポリシー", "バージョン・ライセンス"] {
            app.buttons["homeMenu"].tap()
            app.buttons["ヘルプ・情報"].tap()
            app.buttons[title].tap()
            XCTAssertTrue(app.buttons["戻る"].waitForExistence(timeout: 5))
            XCTAssertFalse(app.staticTexts["同梱文書を読み込めません。"].exists)
            attachScreen(title)
            app.buttons["戻る"].tap()
        }
    }

    func testPlaybackSettingsFromHome() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["CPU速度"].tap()
        for speed in ["0.8", "0.9", "1.0", "1.1", "1.2"] {
            let option = app.buttons[speed + "倍"]
            XCTAssertTrue(option.waitForExistence(timeout: 5), app.debugDescription)
            option.tap()
        }
        attachScreen("CPU speed five choices")
        app.buttons["戻る"].tap()
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["サウンド"].tap()
        let sound = app.switches["soundEnabled"]
        XCTAssertTrue(sound.waitForExistence(timeout: 5))
        XCTAssertEqual(sound.value as? String, "1")
        // SwiftUI exposes the whole labelled row as a Switch. Tap its visible trailing control.
        let thumb = sound.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5))
        thumb.tap()
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '0'"), object: sound)], timeout: 5), .completed)
        thumb.tap()
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '1'"), object: sound)], timeout: 5), .completed)
        attachScreen("Sound ambient policy")
        app.buttons["戻る"].tap()
        app.buttons["playPC1245"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
        home(app)
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["CPU速度"].tap()
        app.buttons["0.8倍"].tap(); app.buttons["戻る"].tap()
        app.buttons["playPC1245"].tap(); waitFor("PAUSED", in: app)
    }

    func testControllerSettingsAndNativeMenuDismissal() {
        let app = launchProbe("--navigation-probe", home: true)
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["コントローラ設定"].tap()
        let enabled = app.switches["controllerEnabled"]
        XCTAssertTrue(enabled.waitForExistence(timeout: 5))
        XCTAssertEqual(enabled.value as? String, "0")
        enabled.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '1'"), object: enabled)], timeout: 5), .completed)
        app.swipeUp()
        let binding = app.buttons["binding_LEFT"]
        XCTAssertTrue(binding.waitForExistence(timeout: 5))
        if !binding.isHittable { app.swipeUp() }
        binding.tap()
        let key = app.buttons["assign_A"]
        for _ in 0..<10 {
            if key.exists && key.isHittable { break }
            app.swipeUp()
        }
        XCTAssertTrue(key.isHittable, app.debugDescription); key.tap()
        XCTAssertTrue(binding.waitForExistence(timeout: 5))
        XCTAssertTrue(binding.label.contains("A"), binding.label)
        attachScreen("Controller assignment and disconnected status")
        app.buttons["戻る"].tap()
        app.buttons["playPC1245"].tap(); waitFor("RUNNING", in: app)
        app.buttons["playerMenu"].tap()
        XCTAssertTrue(app.buttons["エミュレータ操作"].waitForExistence(timeout: 5))
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.8)).tap()
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.buttons["エミュレータ操作"])], timeout: 5), .completed)
        playerAction(app, "エミュレータ操作", "一時停止"); waitFor("PAUSED", in: app)
        playerAction(app, "エミュレータ操作", "実行"); waitFor("RUNNING", in: app)
        home(app)
        app.buttons["playPC1245"].tap(); waitFor("RUNNING", in: app)
        app.buttons["runState"].tap(); waitFor("PAUSED", in: app)
    }

    func testPc125xSelectionSwitchCancelModesAndProcessRestoration() {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        func select(_ name: String) {
            let picker = app.buttons["model-pc-1251"]
            for _ in 0..<3 { if picker.isHittable { break }; app.swipeUp() }
            XCTAssertTrue(picker.isHittable, app.debugDescription)
            picker.tap(); app.buttons[name].tap()
        }
        select("PC-1250")
        app.buttons["play-pc-1251"].tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        app.alerts.buttons["キャンセル"].tap()
        app.buttons["play-pc-1251"].tap(); app.alerts.buttons["切替"].tap()
        waitFor("RUNNING", in: app)
        XCTAssertTrue(app.staticTexts["PC-1250"].exists)
        app.buttons["pro"].tap(); XCTAssertEqual(app.buttons["pro"].label, "PRO")
        app.buttons["pro"].tap(); XCTAssertEqual(app.buttons["pro"].label, "RUN")
        playerAction(app, "動作モード", "RSV")
        XCTAssertEqual(app.buttons["pro"].label, "RUN")
        XCTAssertEqual(app.staticTexts["symbol_RESERVE"].value as? String, "点灯")
        playerAction(app, "エミュレータ操作", "リセット")
        XCTAssertEqual(app.buttons["pro"].label, "RUN")
        playerAction(app, "表示", "液晶を拡大")
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
        rotateAndSettle(.landscapeRight)
        XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
        playerAction(app, "表示", "液晶を拡大")
        XCTAssertTrue(app.buttons["key_BREAK"].exists)
        attachScreen("PC-1250 fixed mode symbols")
        home(app); select("PC-1255")
        app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：PC-1250"].waitForExistence(timeout: 15))
        let picker = app.buttons["model-pc-1251"]
        for _ in 0..<3 { if picker.isHittable { break }; app.swipeUp() }
        XCTAssertTrue(picker.label.contains("PC-1255"), app.debugDescription)
        for name in ["PC-1255", "PC-1251"] {
            select(name)
            app.buttons["play-pc-1251"].tap(); app.alerts.buttons["切替"].tap()
            waitFor("RUNNING", in: app)
            XCTAssertTrue(app.staticTexts[name].exists)
            app.buttons["key_BREAK"].press(forDuration: 0.2)
            XCUIDevice.shared.press(.home); app.activate(); waitFor("PAUSED", in: app)
            home(app)
        }
    }

    func testPc126xTwoRowLcdModesSwitchAndRestore() {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        rotateAndSettle(.landscapeLeft)
        func select(_ name: String) {
            let picker = app.buttons["model-pc-1261"]
            revealInMachineList(picker, app: app)
            picker.tap()
            let choice = app.buttons[name]
            XCTAssertTrue(choice.waitForExistence(timeout: 5), app.debugDescription)
            choice.tap()
        }
        select("PC-1260")
        app.buttons["play-pc-1261"].tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
        app.alerts.buttons["キャンセル"].tap()
        app.buttons["play-pc-1261"].tap(); app.alerts.buttons["切替"].tap()
        waitFor("RUNNING", in: app)
        XCTAssertTrue(app.staticTexts["PC-1260"].exists)
        XCTAssertTrue(app.staticTexts["lcd"].label.contains("24桁×2行"))
        expectLabel(app.staticTexts["symbol_KANA"], contains: "KANA")
        for id in ["symbol_KANA", "symbol_SMALL", "symbol_SHIFT", "symbol_ERROR"] {
            XCTAssertEqual(app.staticTexts[id].value as? String, "点灯")
        }
        app.buttons["pro"].tap(); XCTAssertEqual(app.buttons["pro"].label, "PRO")
        XCTAssertEqual(app.staticTexts["symbol_PRO"].value as? String, "点灯")
        app.buttons["pro"].tap(); XCTAssertEqual(app.buttons["pro"].label, "RUN")
        playerAction(app, "動作モード", "RSV")
        XCTAssertEqual(app.buttons["pro"].label, "RUN")
        XCTAssertEqual(app.staticTexts["symbol_RESERVE"].value as? String, "点灯")
        app.buttons["key_BREAK"].press(forDuration: 0.2)
        attachScreen("PC-1260 two-row LCD and RSV")
        playerAction(app, "表示", "液晶を拡大")
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
        rotateAndSettle(.landscapeRight)
        XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
        attachScreen("PC-1260 two-row Controller Display")
        playerAction(app, "表示", "液晶を拡大")
        home(app); select("PC-1261")
        app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：PC-1260"].waitForExistence(timeout: 15))
        select("PC-1261")
        app.buttons["play-pc-1261"].tap(); app.alerts.buttons["切替"].tap()
        waitFor("RUNNING", in: app)
        XCTAssertTrue(app.staticTexts["PC-1261"].exists)
        XCUIDevice.shared.press(.home); app.activate(); waitFor("PAUSED", in: app)
        playerAction(app, "エミュレータ操作", "リセット")
        waitFor("RUNNING", in: app); XCTAssertEqual(app.buttons["pro"].label, "RUN")
    }

    func testPc1350FourRowsModeKeyBothShiftsAndControllerDisplay() {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        rotateAndSettle(.landscapeLeft)
        let play = app.buttons["play-pc-1350"]
        revealInMachineList(play, app: app)
        play.tap(); app.alerts.buttons["切替"].tap(); waitFor("RUNNING", in: app)
        XCTAssertTrue(app.staticTexts["PC-1350"].exists)
        XCTAssertFalse(app.buttons["pro"].exists)
        XCTAssertTrue(app.staticTexts["lcd"].label.contains("25桁×4行"))
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 62)
        for id in ["key_SHIFT_LEFT", "key_SHIFT_RIGHT", "key_MODE", "key_KANA", "key_INSERT", "key_DELETE"] {
            XCTAssertTrue(app.buttons[id].isHittable, id)
            app.buttons[id].press(forDuration: 0.15)
            XCTAssertEqual(app.buttons[id].value as? String, "解放")
        }
        for id in ["symbol_RUN", "symbol_PRO", "symbol_KANA", "symbol_SMALL", "symbol_SHIFT", "symbol_DEF"] {
            XCTAssertEqual(app.staticTexts[id].value as? String, "点灯")
        }
        attachScreen("PC-1350 full four-row display")
        app.buttons["playerMenu"].tap(); XCTAssertFalse(app.buttons["動作モード"].exists)
        app.buttons["表示"].tap(); app.buttons["液晶を拡大"].tap()
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
        rotateAndSettle(.landscapeRight)
        XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
        attachScreen("PC-1350 Controller Display")
        playerAction(app, "表示", "液晶を拡大")
        XCUIDevice.shared.press(.home); app.activate(); waitFor("PAUSED", in: app)
        playerAction(app, "エミュレータ操作", "リセット"); waitFor("RUNNING", in: app)
        home(app); app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：PC-1350"].waitForExistence(timeout: 15))
    }

    func testPc140xAnd1450ScientificKeysSymbolsSwitchAndRestore() {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        rotateAndSettle(.landscapeLeft)
        func select(_ name: String) {
            let picker = app.buttons["model-pc-1401"]
            revealInMachineList(picker, app: app); picker.tap()
            let choice = app.buttons[name]
            XCTAssertTrue(choice.waitForExistence(timeout: 5)); choice.tap()
        }
        select("PC-1402")
        app.buttons["play-pc-1401"].tap(); app.alerts.buttons["キャンセル"].tap()
        app.buttons["play-pc-1401"].tap(); app.alerts.buttons["切替"].tap()
        waitFor("RUNNING", in: app)
        for name in ["PC-1402", "PC-1401", "PC-1450"] {
            XCTAssertTrue(app.staticTexts[name].exists)
            XCTAssertFalse(app.buttons["pro"].exists)
            XCTAssertTrue(app.staticTexts["lcd"].label.contains("16桁×1行"))
            for key in ["CAL", "BASIC", "SIN", "COS", "TAN", "LEFT_PAREN", "RIGHT_PAREN"] {
                XCTAssertTrue(app.buttons["key_" + key].isHittable, key)
                app.buttons["key_" + key].press(forDuration: 0.1)
                XCTAssertEqual(app.buttons["key_" + key].value as? String, "解放")
            }
            if name == "PC-1450" {
                for key in ["KANA", "SMALL", "DAKUTEN", "LONG_VOWEL", "LOCK"] {
                    app.buttons["key_" + key].press(forDuration: 0.1)
                    XCTAssertEqual(app.buttons["key_" + key].value as? String, "解放")
                }
            }
            for symbol in ["CAL", "RUN", "PRO", "HYP", "STAT", "PRINT", "ERROR"] {
                XCTAssertEqual(app.staticTexts["symbol_" + symbol].value as? String, "点灯")
            }
            app.buttons["playerMenu"].tap()
            XCTAssertFalse(app.buttons["動作モード"].exists)
            app.buttons["表示"].tap(); app.buttons["液晶を拡大"].tap()
            playerAction(app, "表示", "液晶を拡大")
            attachScreen(name + " scientific keys and LCD symbols")
            playerAction(app, "表示", "液晶を拡大")
            XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
            rotateAndSettle(.landscapeRight)
            XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
            attachScreen(name + " Controller Display")
            playerAction(app, "表示", "液晶を拡大")
            XCUIDevice.shared.press(.home); app.activate(); waitFor("PAUSED", in: app)
            playerAction(app, "エミュレータ操作", "リセット"); waitFor("RUNNING", in: app)
            home(app)
            if name == "PC-1402" {
                select("PC-1401"); app.terminate(); app.launch()
                XCTAssertTrue(app.staticTexts["起動中：PC-1402"].waitForExistence(timeout: 15))
                select("PC-1401"); app.buttons["play-pc-1401"].tap(); app.alerts.buttons["切替"].tap()
            } else if name == "PC-1401" {
                let play = app.buttons["play-pc-1450"]
                revealInMachineList(play, app: app); play.tap(); app.alerts.buttons["切替"].tap()
            }
            if name != "PC-1450" { waitFor("RUNNING", in: app) }
        }
        app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：PC-1450"].waitForExistence(timeout: 15))
    }

    func testPc1401DisplayAfterRelaunch() {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        rotateAndSettle(.landscapeLeft)
        let play = app.buttons["play-pc-1401"]
        revealInMachineList(play, app: app); play.tap(); app.alerts.buttons["切替"].tap()
        waitFor("RUNNING", in: app)
        home(app); app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：PC-1401"].waitForExistence(timeout: 15))
        func synchronize(_ orientation: UIDeviceOrientation) {
            // Relaunch can leave XCTest's screenshot orientation behind the app's landscape window.
            XCUIDevice.shared.orientation = .portrait
            rotateAndSettle(orientation == .landscapeLeft ? .landscapeRight : .landscapeLeft)
            rotateAndSettle(orientation)
        }
        synchronize(.landscapeLeft)
        revealInMachineList(play, app: app); play.tap(); waitFor("RUNNING", in: app)
        XCTAssertFalse(app.buttons["pro"].exists)
        app.buttons["playerMenu"].tap(); XCTAssertFalse(app.buttons["動作モード"].exists)
        app.buttons["表示"].tap(); app.buttons["液晶を拡大"].tap()
        playerAction(app, "表示", "液晶を拡大")
        synchronize(.landscapeLeft)
        for key in ["CAL", "BASIC", "SIN", "NUM_7", "ENTER"] { XCTAssertTrue(app.buttons["key_" + key].isHittable) }
        let display = app.staticTexts["lcd"]
        XCTAssertTrue(display.label.contains("16桁×1行"))
        XCTAssertGreaterThan(display.frame.width, 200); XCTAssertGreaterThan(display.frame.height, 10)
        XCTAssertTrue(app.frame.contains(display.frame))
        attachScreen("PC-1401 full display after orientation synchronization")
        playerAction(app, "表示", "液晶を拡大")
        synchronize(.landscapeRight)
        XCTAssertTrue(app.frame.contains(display.frame)); XCTAssertGreaterThan(display.frame.width, 200)
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
        attachScreen("PC-1401 Controller Display after orientation synchronization")
    }

    func testPc1360kKanjiPlayer() {
        checkBankedMachine("pc-1360k", columns: 25, rows: 4, count: 65,
            keys: ["MODE", "KANJI", "HIRA_KATA", "YJ", "KANJI_FIX", "KANJI_CONVERT", "SHIFT_LEFT"],
            symbols: ["RUN", "PRO", "HIRAGANA", "KATAKANA", "S", "SMALL", "SHIFT", "DEF"])
    }
    func testPc1360BankedFourRowPlayer() {
        checkBankedMachine("pc-1360", columns: 25, rows: 4, count: 60,
            keys: ["MODE", "KANA", "SMALL", "INSERT", "DELETE", "SHIFT_LEFT"], symbols: ["RUN", "PRO", "KANA", "SMALL", "SHIFT", "DEF"])
    }
    func testPc1460BankedScientificPlayer() {
        checkBankedMachine("pc-1460", columns: 24, rows: 1, count: 81,
            keys: ["CAL", "BASIC", "KANA", "SMALL", "LOCK", "SIN"], symbols: ["CAL", "RUN", "PRO", "MATRIX", "STAT", "PRINT"])
    }
    func testPc1470uBankedTwoRowPlayer() {
        checkBankedMachine("pc-1470u", columns: 24, rows: 2, count: 81,
            keys: ["CAL", "BASIC", "LOCK", "SHIFT", "MEMORY_STORE", "MEMORY_RECALL", "MEMORY_ADD", "STAT"], symbols: ["CAL", "AER", "RUN", "PRO", "MATRIX", "DBL", "BATTERY"])
    }
    private func checkBankedMachine(_ id: String, columns: Int, rows: Int, count: Int, keys: [String], symbols: [String]) {
        let app = XCUIApplication()
        app.launchArguments = ["--series-probe", "-AppleLanguages", "(ja)"]
        app.launchEnvironment["PGP_SERIES_PROBE_ID"] = UUID().uuidString
        app.launch()
        XCTAssertTrue(app.buttons["playPC1245"].waitForExistence(timeout: 15))
        func synchronize(_ orientation: UIDeviceOrientation) {
            XCUIDevice.shared.orientation = .portrait
            rotateAndSettle(orientation == .landscapeLeft ? .landscapeRight : .landscapeLeft)
            rotateAndSettle(orientation)
        }
        synchronize(.landscapeLeft)
        let play = app.buttons["play-" + id]
        revealInMachineList(play, app: app); play.tap(); app.alerts.buttons["切替"].tap(); waitFor("RUNNING", in: app)
        XCTAssertTrue(app.staticTexts["lcd"].label.contains("\(columns)桁×\(rows)行"))
        XCTAssertFalse(app.buttons["pro"].exists)
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, count)
        for key in keys {
            XCTAssertTrue(app.buttons["key_" + key].isHittable, key)
            app.buttons["key_" + key].press(forDuration: 0.1)
            XCTAssertEqual(app.buttons["key_" + key].value as? String, "解放")
        }
        for symbol in symbols { XCTAssertEqual(app.staticTexts["symbol_" + symbol].value as? String, "点灯") }
        attachScreen(id + " full display")
        app.buttons["playerMenu"].tap(); XCTAssertFalse(app.buttons["動作モード"].exists)
        app.buttons["表示"].tap(); app.buttons["液晶を拡大"].tap()
        synchronize(.landscapeRight)
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'key_' ")).count, 0)
        XCTAssertGreaterThan(app.staticTexts["lcd"].frame.width, 200)
        XCTAssertTrue(app.frame.contains(app.staticTexts["lcd"].frame))
        attachScreen(id + " Controller Display")
        playerAction(app, "表示", "液晶を拡大")
        XCUIDevice.shared.press(.home); app.activate(); waitFor("PAUSED", in: app)
        playerAction(app, "エミュレータ操作", "リセット"); waitFor("RUNNING", in: app)
        home(app); app.terminate(); app.launch()
        XCTAssertTrue(app.staticTexts["起動中：" + id.uppercased()].waitForExistence(timeout: 15))
    }

    private func revealInMachineList(_ element: XCUIElement, app: XCUIApplication) {
        XCTAssertTrue(element.waitForExistence(timeout: 10))
        let scroll = app.scrollViews.firstMatch
        for _ in 0..<24 {
            // Lazy grids can remove an offscreen accessibility node after the first drag.
            if !element.exists {
                let start = scroll.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
                start.press(forDuration: 0.05, thenDragTo: scroll.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)), withVelocity: .slow, thenHoldForDuration: 0.2)
                continue
            }
            let frame = element.frame
            if element.isHittable && frame.minY >= app.frame.minY + 90 && frame.maxY <= app.frame.maxY - 60 { return }
            // A fixed flick can jump across the visible range repeatedly on a tall iPhone.
            // Move toward the target by its measured distance and stop before releasing.
            let distance = max(-scroll.frame.height * 0.25,
                               min(scroll.frame.height * 0.25, frame.midY - app.frame.midY))
            let start = scroll.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6))
            let end = start.withOffset(CGVector(dx: 0, dy: -distance))
            start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        XCTAssertTrue(element.isHittable, app.debugDescription)
    }

    private func launchProbe(_ argument: String = "--structural-probe", home: Bool = false, language: String = "ja") -> XCUIApplication {
        XCUIDevice.shared.orientation = .landscapeLeft
        let app = XCUIApplication()
        app.launchArguments = [argument, "-AppleLanguages", "(\(language))"]
        app.launch()
        XCTAssertTrue(app.buttons[home ? "playPC1245" : "runState"].waitForExistence(timeout: 10))
        rotateAndSettle(.landscapeLeft)
        return app
    }
    private func playerAction(_ app: XCUIApplication, _ group: String, _ action: String) {
        app.buttons["playerMenu"].tap()
        app.buttons[group].tap()
        // Scientific skins also expose a CAL key; select the native menu action explicitly.
        app.buttons.matching(NSPredicate(format: "(label == %@ OR identifier == %@) AND NOT (identifier BEGINSWITH 'key_')", action, action)).firstMatch.tap()
    }
    private func home(_ app: XCUIApplication) {
        app.buttons["playerMenu"].tap()
        app.buttons["ホームへ戻る"].tap()
        XCTAssertTrue(app.scrollViews["homeMachineScroll"].waitForExistence(timeout: 5))
    }
    private func openRomManagement(_ app: XCUIApplication) {
        app.buttons["homeMenu"].tap(); app.buttons["設定"].tap(); app.buttons["ROM管理"].tap()
        XCTAssertTrue(app.buttons["romImportManager"].waitForExistence(timeout: 5))
    }
    private func saveLocalExport(_ app: XCUIApplication) {
        let save = app.buttons.matching(NSPredicate(format: "label IN %@ AND identifier != %@", ["Export", "Save", "書き出す", "保存"], "exportProgram")).firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 10), app.debugDescription)
        let fixture = app.cells.matching(NSPredicate(format: "label CONTAINS %@", "picker-test.bas")).firstMatch
        // iOS 18.5 may show Documents while Save remains disabled until a
        // destination is explicitly selected through the local-storage browser.
        if !fixture.waitForExistence(timeout: 3) || !save.isEnabled {
            let local = app.buttons.matching(NSPredicate(format: "label IN %@", ["On My iPhone", "このiPhone内"])).firstMatch
            if local.exists { local.tap() }
            let folder = app.cells.containing(NSPredicate(format: "label CONTAINS %@", "Pokecom SC61 Player")).firstMatch
            XCTAssertTrue(folder.waitForExistence(timeout: 5), app.debugDescription)
            folder.tap()
        }
        // Folder navigation is asynchronous; an enabled Save may still belong to its parent.
        XCTAssertTrue(fixture.waitForExistence(timeout: 10), app.debugDescription)
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: save)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 15), .completed, app.debugDescription)
        attachScreen("Local export destination")
        save.tap()
        let replace = app.alerts.buttons.matching(NSPredicate(format: "label IN %@", ["Replace", "置き換える", "置き換え"])).firstMatch
        if replace.waitForExistence(timeout: 2) { replace.tap() }
    }
    private func cancelPicker(_ app: XCUIApplication) {
        // Export pickers on iOS 18.5 also expose Cancel as a stale Other node,
        // overlapping More, rather than a tappable Button. Do not key this on OS version.
        let local = app.cells.matching(NSPredicate(format: "label CONTAINS %@", "picker-test.bas")).firstMatch
        XCTAssertTrue(local.waitForExistence(timeout: 15), app.debugDescription)
        for step in 0..<3 {
            let cancel = app.buttons.matching(NSPredicate(format: "label IN %@", ["Cancel", "キャンセル"])).firstMatch
            if cancel.exists && cancel.isHittable {
                cancel.tap()
                return
            }
            // Documents -> On My iPhone -> Browse -> Close. Re-read the real bar
            // each time: its top is 0 on iOS 18.5 and 24 on the iOS 26 test iPhone.
            let bar = app.navigationBars["FullDocumentManagerViewControllerNavigationBar"]
            XCTAssertTrue(bar.waitForExistence(timeout: 5), app.debugDescription)
            let frame = bar.frame
            XCTAssertGreaterThanOrEqual(frame.height, 44, app.debugDescription)
            attachScreen("Picker cancellation navigation \(step)")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0))
                .withOffset(CGVector(dx: frame.minX + 60 - app.frame.minX,
                                     dy: frame.minY + 22 - app.frame.minY)).tap()
        }
        // Every caller asserts the cancellation result and restored CPU intent.
    }
    private func localFile(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        let file = app.cells.matching(NSPredicate(format: "label CONTAINS %@", name)).firstMatch
        // A fresh Simulator has no Recents. Navigate without changing the product picker policy.
        if !file.waitForExistence(timeout: 2) {
            let browse = app.buttons.matching(NSPredicate(format: "label IN %@", ["Browse", "ブラウズ"])).firstMatch
            if browse.exists { browse.tap() }
            let local = app.buttons.matching(NSPredicate(format: "label IN %@", ["On My iPhone", "このiPhone内"])).firstMatch
            if local.waitForExistence(timeout: 3) { local.tap() }
            else {
                let localCell = app.cells.containing(NSPredicate(format: "label IN %@", ["On My iPhone", "このiPhone内"])).firstMatch
                if localCell.exists { localCell.tap() }
            }
            let folder = app.cells.containing(NSPredicate(format: "label CONTAINS %@", "Pokecom SC61 Player")).firstMatch
            if folder.waitForExistence(timeout: 3) { folder.tap() }
        }
        XCTAssertTrue(file.waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertTrue(file.isEnabled)
        return file
    }
    private func waitFor(_ state: String, in app: XCUIApplication) {
        expectLabel(app.buttons["runState"], contains: ["RUNNING": "実行中", "PAUSED": "一時停止中", "FAULTED": "エラー停止"][state] ?? state)
    }
    private func expectLabel(_ element: XCUIElement, contains text: String) {
        let result = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", text), object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [result], timeout: 10), .completed)
    }
    private func attachScreen(_ title: String) {
        // Accessibility can settle before the native menu's closing animation and skin redraw.
        let drawn = expectation(description: "Skin redraw before screenshot")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { drawn.fulfill() }
        wait(for: [drawn], timeout: 3)
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = title; screenshot.lifetime = .keepAlways; add(screenshot)
    }
    private func rotateAndSettle(_ orientation: UIDeviceOrientation) {
        XCUIDevice.shared.orientation = orientation
        let settled = expectation(description: "UIKit rotation settled")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { settled.fulfill() }
        wait(for: [settled], timeout: 3)
    }
}
