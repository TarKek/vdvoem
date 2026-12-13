import XCTest

// Compose 1.9 exposes editable inputs as TextView on iOS, including single-line
// OutlinedTextField. UIKit hosts may expose TextField; accept both native roles.
private func sharedTextInputs(in application: XCUIApplication) -> XCUIElementQuery {
    application.descendants(matching: .any).matching(NSPredicate(
        format: "elementType == %d OR elementType == %d",
        XCUIElement.ElementType.textField.rawValue,
        XCUIElement.ElementType.textView.rawValue
    ))
}

private func dismissKeyboardIntroduction(in application: XCUIApplication) {
    // Fresh iOS simulators can show the system slide-to-type introduction on
    // first focus. It consumes typeText while the Compose field remains empty.
    let introduction = application.otherElements["UIContinuousPathIntroductionView"].firstMatch
    if introduction.waitForExistence(timeout: 2) {
        let proceed = introduction.buttons.matching(NSPredicate(
            format: "label == %@ OR label == %@", "Continue", "Продолжить"
        )).firstMatch
        XCTAssertTrue(proceed.waitForExistence(timeout: 5), "System keyboard introduction must expose Continue")
        proceed.tap()
    }
}

/// Runs the actual shared Compose UI. Screenshots are evidence, not pixel-diff assertions.
final class AppSmokeTests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testPairKeyboardThemesLargeTextAndRelaunch() throws {
        let application = XCUIApplication()
        application.launchArguments = ["-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"]
        application.launch()
        assertHome(application)
        attachScreen("01-home-light")

        let pair = application.descendants(matching: .any).matching(
            NSPredicate(format: "label == %@ OR label == %@", "Пара: изменить", "Couple: edit")
        ).firstMatch
        XCTAssertTrue(pair.waitForExistence(timeout: 20), "Pair editor must be accessible from Home")
        pair.tap()
        let fields = sharedTextInputs(in: application)
        XCTAssertTrue(fields.firstMatch.waitForExistence(timeout: 10), "Shared pair editor is visible")
        XCTAssertGreaterThanOrEqual(fields.count, 2)
        assertFormattedResources(application)
        replaceText(in: fields.element(boundBy: 0), with: "CI Anna")
        replaceText(in: fields.element(boundBy: 1), with: "CI Victor")
        XCTAssertTrue(application.keyboards.firstMatch.waitForExistence(timeout: 10))
        attachScreen("02-pair-keyboard")

        let save = application.buttons.matching(
            NSPredicate(format: "label == %@ OR label == %@", "Сохранить", "Save")
        ).firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 10), "Save is exposed by Compose accessibility")
        XCTAssertTrue(save.isEnabled, "Both names must be entered before saving")
        if !save.isHittable {
            application.swipeUp()
        }
        XCTAssertTrue(save.isHittable, "Save must remain reachable above the keyboard")
        save.tap()
        assertHome(application)
        assertPair(application)
        application.terminate()
        application.launch()
        assertHome(application)
        assertPair(application)
        attachScreen("03-after-process-relaunch")

        XCUIDevice.shared.orientation = .landscapeLeft
        assertHome(application)
        attachScreen("04-landscape")
        XCUIDevice.shared.orientation = .portrait
    }

    func testCurrentSystemAppearanceAndTextSize() {
        let application = XCUIApplication()
        application.launchArguments = ["-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"]
        application.launch()
        assertHome(application)
        attachScreen("system-appearance-and-text-size")
    }

    func testJoinInviteFieldAfterDismissingKeyboard() {
        let application = XCUIApplication()
        application.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        application.launch()
        assertHome(application)

        action(application, "More").tap()
        // A fresh More screen already shows the connection row. Swiping down at
        // its top starts Compose overscroll; XCTest can then tap stale bounds.
        action(application, "Data sharing settings", contains: true).tap()

        let inputs = sharedTextInputs(in: application)
        let formVisible = inputs.firstMatch.waitForExistence(timeout: 10)
        attachScreen("pair-form-after-navigation")
        if !formVisible {
            let hierarchy = XCTAttachment(string: application.debugDescription)
            hierarchy.name = "pair-form-navigation-hierarchy"
            hierarchy.lifetime = .keepAlways
            add(hierarchy)
        }
        XCTAssertTrue(formVisible, "The connection row must open the shared pair form")
        XCTAssertEqual(inputs.count, 4, "The unconnected pair form exposes four shared inputs")
        let server = inputs.element(boundBy: 0)
        server.tap()
        dismissKeyboardIntroduction(in: application)
        server.typeText("https://example.invalid")

        let keyboard = application.keyboards.firstMatch
        XCTAssertTrue(keyboard.waitForExistence(timeout: 10))
        action(application, "New couple").tap()
        let keyboardHidden = expectation(
            for: NSPredicate(format: "exists == false"), evaluatedWith: keyboard
        )
        wait(for: [keyboardHidden], timeout: 10)

        let invite = inputs.element(boundBy: 3)
        for _ in 0..<8 {
            if invite.exists && invite.isHittable { break }
            application.swipeUp()
        }
        XCTAssertTrue(invite.exists, "The invite input remains in the shared pair form")
        XCTAssertTrue(invite.isHittable, "The invite input is reachable after dismissing the keyboard")
    }

    private func replaceText(in field: XCUIElement, with value: String) {
        field.tap()
        dismissKeyboardIntroduction(in: XCUIApplication())
        // The CI simulator starts with a fresh app container. Avoid synthetic
        // delete key events: their semantics differ between iOS keyboard layouts.
        field.typeText(value)
        let entered = NSPredicate(format: "value CONTAINS %@ OR label CONTAINS %@", value, value)
        expectation(for: entered, evaluatedWith: field)
        waitForExpectations(timeout: 10)
    }

    private func assertHome(_ application: XCUIApplication) {
        let home = application.descendants(matching: .any).matching(
            NSPredicate(format: "label == %@ OR label == %@", "Главная", "Home")
        ).firstMatch
        XCTAssertTrue(home.waitForExistence(timeout: 30), "The shared Compose home is visible")
        assertFormattedResources(application)
    }

    private func action(
        _ application: XCUIApplication,
        _ title: String,
        contains: Bool = false
    ) -> XCUIElement {
        let predicate = contains
            ? NSPredicate(format: "label CONTAINS %@", title)
            : NSPredicate(format: "label == %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@",
                          title, title + "\n", title + ", ")
        let button = application.buttons.matching(predicate).firstMatch
        if button.exists { return button }
        return application.descendants(matching: .any).matching(predicate).firstMatch
    }

    private func assertFormattedResources(_ application: XCUIApplication) {
        let marker = application.descendants(matching: .any).matching(
            NSPredicate(format: "label MATCHES %@", ".*%(?:[0-9]+\\$)?[ds].*|.*\\\\['\"].*")
        ).firstMatch
        XCTAssertFalse(marker.exists, "Shared resources must format counts and decode apostrophes")
    }

    private func assertPair(_ application: XCUIApplication) {
        let anna = application.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", "CI Anna")
        ).firstMatch
        let victor = application.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", "CI Victor")
        ).firstMatch
        XCTAssertTrue(anna.waitForExistence(timeout: 15), "Saved first name survives process restart")
        XCTAssertTrue(victor.waitForExistence(timeout: 15), "Saved second name survives process restart")
    }

    private func attachScreen(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}

/// Opt-in Android -> iOS -> Android exchange. The Android peer must first create
/// the disposable pair and A-<marker> through its installed repositories and sync implementation.
/// Kept in this file because the Xcode project has explicit source references.
final class SyncE2ETests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
        executionTimeAllowance = 360
    }

    func testAndroidEventExchangeAndRelaunch() throws {
        let environment = ProcessInfo.processInfo.environment
        guard environment["SYNC_E2E_ENABLED"] == "1" else {
            throw XCTSkip("Use the dedicated ios-sync-e2e runner with a disposable backend")
        }
        let backend = try XCTUnwrap(environment["SYNC_E2E_BACKEND_URL"], "Runner backend is missing")
        let invite = try XCTUnwrap(environment["SYNC_E2E_INVITE_CODE"], "Runner invite is missing")
        let marker = try XCTUnwrap(environment["SYNC_E2E_MARKER"], "Runner marker is missing")
        let components = try XCTUnwrap(URLComponents(string: backend), "Invalid backend URL")
        XCTAssertEqual(components.scheme, "https", "Use the disposable HTTPS backend")
        let host = try XCTUnwrap(components.host, "Backend host is missing")
        XCTAssertFalse(host.contains("185.213.240.43") || host.contains("185-213-240-43"),
                       "The production backend is forbidden")
        XCTAssertNotNil(backend.range(
            of: "\\Ahttps://(?:[a-z0-9]+(?:-[a-z0-9]+)*\\.trycloudflare\\.com|[a-z0-9]+\\.app\\.lhr\\.life)\\z",
            options: .regularExpression
        ), "Use the same disposable Cloudflare or localhost.run HTTPS endpoint as the Android peer")
        XCTAssertNil(components.port)
        XCTAssertTrue(components.path.isEmpty || components.path == "/")
        XCTAssertNil(components.user)
        XCTAssertNil(components.password)
        XCTAssertNil(components.query)
        XCTAssertNil(components.fragment)
        XCTAssertNotNil(invite.range(of: "^[A-Z0-9]{8}$", options: .regularExpression), "Invalid synthetic invite")
        XCTAssertNotNil(marker.range(of: "^[A-Za-z0-9-]{1,48}$", options: .regularExpression),
                           "Use the Android peer's unique synthetic marker")

        let application = XCUIApplication()
        application.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        // Credentials are obtained by the app's normal join request. Only this
        // XCTest process receives the three parameters from the .xctestrun file.
        application.launch()
        XCTAssertTrue(labeled(application, "Home").waitForExistence(timeout: 30))
        openConnection(application)

        // ConnectPairScreen has four eager fields in this order: server, name A,
        // name B, invite. Prefer labels, retaining the known order as a fallback
        // for Compose accessibility versions that expose the input without its label.
        let serverField = formField(application, label: "Server address", index: 0)
        reveal(serverField, in: application)
        serverField.tap()
        dismissKeyboardIntroduction(in: application)
        serverField.typeText(backend)
        let inviteField = formField(application, label: "Invite code", index: 3)
        reveal(inviteField, in: application)
        inviteField.tap()
        dismissKeyboardIntroduction(in: application)
        inviteField.typeText(invite)
        tap(application, "Join")
        XCTAssertTrue(labeled(application, "Couple created").waitForExistence(timeout: 60),
                      "Joining must complete through the real backend")
        tap(application, "Done")
        checkpoint("ios_joined_using_shared_ui")

        openCalendar(application)
        assertEvent("A-" + marker, in: application)
        checkpoint("android_event_received_before_local_create")
        attachExchangeScreen("sync-e2e-01-android-event-received")

        tap(application, "Add event")
        let title = sharedTextInputs(in: application).firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 10), "The shared calendar editor must open")
        title.tap()
        dismissKeyboardIntroduction(in: application)
        title.typeText("B-" + marker)
        // The editor is a modal AlertDialog: the generic reveal() background
        // tap would hit outside the dialog and dismiss it before Save is
        // located. Keep the dialog open and scroll only within its viewport.
        let save = labeled(application, "Save")
        for _ in 0..<8 {
            if save.exists && save.isHittable { break }
            application.swipeUp()
        }
        XCTAssertTrue(save.waitForExistence(timeout: 10), "The event editor must expose Save")
        XCTAssertTrue(save.isEnabled, "Save must be enabled after entering the event title")
        XCTAssertTrue(save.isHittable, "Save must remain reachable in the event editor")
        save.tap()
        waitUntil("The calendar editor must close after saving", timeout: 15) {
            !title.exists
        }
        assertEvent("B-" + marker, in: application)
        checkpoint("ios_event_created_using_shared_ui")

        openConnection(application)
        XCTAssertTrue(labeled(application, "Couple connected").waitForExistence(timeout: 20))
        tap(application, "Sync now")
        waitUntil("Manual sync must finish within the bounded timeout", timeout: 60) {
            let sync = self.labeled(application, "Sync now")
            return sync.exists && sync.isEnabled && !self.labeled(application, "Syncing…").exists
        }
        tap(application, "Back")
        // The pending row sits between the connection row and the Data heading.
        // Materialize that part of More before testing the row's absence.
        let dataHeading = labeled(application, "Data")
        reveal(dataHeading, in: application)
        let connection = labeled(application, "Data sharing settings", contains: true)
        XCTAssertTrue(connection.isHittable, "The pending-row area must remain on screen")
        let pending = application.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", "Not sent:")
        ).firstMatch
        waitUntil("The UI must acknowledge all pending changes after manual sync", timeout: 20) {
            dataHeading.isHittable && connection.isHittable && !pending.exists
        }
        checkpoint("ios_manual_sync_finished_with_no_pending_changes")

        openCalendar(application)
        assertEvent("A-" + marker, in: application)
        assertEvent("B-" + marker, in: application)
        attachExchangeScreen("sync-e2e-02-after-exchange")
        application.terminate()
        XCTAssertEqual(application.state, .notRunning)
        let relaunchedApplication = XCUIApplication()
        relaunchedApplication.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        relaunchedApplication.launch()
        XCTAssertTrue(labeled(relaunchedApplication, "Home").waitForExistence(timeout: 30))
        openConnection(relaunchedApplication)
        XCTAssertTrue(labeled(relaunchedApplication, "Couple connected").waitForExistence(timeout: 20),
                      "The joined pair must survive process relaunch")
        checkpoint("ios_pair_connection_visible_after_process_relaunch")
        openCalendar(relaunchedApplication)
        assertEvent("A-" + marker, in: relaunchedApplication)
        assertEvent("B-" + marker, in: relaunchedApplication)
        attachExchangeScreen("sync-e2e-03-after-process-relaunch")
        checkpoint("both_events_visible_after_process_relaunch")
        // The separate Android peer still has to sync and assert B-<marker>.
        // These milestones deliberately do not claim that reverse receipt.
    }

    func testEventsSurviveColdLaunchWithoutBackend() throws {
        let environment = ProcessInfo.processInfo.environment
        guard environment["SYNC_E2E_ENABLED"] == "1",
              environment["SYNC_E2E_OFFLINE_CONFIRMED"] == "1" else {
            throw XCTSkip("Run on the joined simulator after the disposable backend has stopped")
        }
        let marker = try XCTUnwrap(environment["SYNC_E2E_MARKER"])
        XCTAssertNotNil(marker.range(of: "^[A-Za-z0-9-]{1,48}$", options: .regularExpression))
        let backend = try XCTUnwrap(environment["SYNC_E2E_BACKEND_URL"])
        XCTAssertNotNil(backend.range(
            of: "\\Ahttps://(?:[a-z0-9]+(?:-[a-z0-9]+)*\\.trycloudflare\\.com|[a-z0-9]+\\.app\\.lhr\\.life)\\z",
            options: .regularExpression
        ), "The saved pair must use the same disposable endpoint")
        let application = XCUIApplication()
        application.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        application.terminate()
        XCTAssertEqual(application.state, .notRunning)
        application.launch()
        XCTAssertTrue(labeled(application, "Home").waitForExistence(timeout: 30))
        openConnection(application)
        XCTAssertTrue(labeled(application, "Couple connected").waitForExistence(timeout: 20),
                      "The saved pair must remain configured while the backend is unavailable")
        XCTAssertTrue(labeled(application, backend, contains: true).exists,
                      "The saved backend URL must survive the offline cold launch")
        openCalendar(application)
        assertEvent("A-" + marker, in: application)
        assertEvent("B-" + marker, in: application)
        attachExchangeScreen("sync-e2e-04-offline-cold-launch")
        checkpoint("both_events_visible_after_offline_cold_launch")
        application.terminate()
    }

    private func openConnection(_ application: XCUIApplication) {
        tap(application, "More")
        // Avoid overscrolling a fresh More screen: only reveal the row when it
        // is actually outside the viewport (the smoke regression covers this).
        let connection = labeled(application, "Data sharing settings", contains: true)
        for _ in 0..<4 {
            if connection.exists && connection.isHittable { break }
            application.swipeDown()
        }
        tap(application, "Data sharing settings", contains: true)
    }

    private func openCalendar(_ application: XCUIApplication) {
        tap(application, "More")
        scrollToTop(application)
        tap(application, "All sections", contains: true)
        tap(application, "Calendar", contains: true)
        XCTAssertTrue(labeled(application, "Add event").waitForExistence(timeout: 15))
    }

    private func formField(_ application: XCUIApplication, label: String, index: Int) -> XCUIElement {
        let inputs = sharedTextInputs(in: application)
        let field = inputs.matching(
            NSPredicate(format: "label CONTAINS %@ OR placeholderValue CONTAINS %@", label, label)
        ).firstMatch
        if field.exists { return field }
        XCTAssertTrue(inputs.firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(inputs.count, 4, "The unconnected form must expose all four shared inputs")
        return inputs.element(boundBy: index)
    }

    private func labeled(_ application: XCUIApplication, _ text: String, contains: Bool = false) -> XCUIElement {
        let predicate = contains
            ? NSPredicate(format: "label CONTAINS %@", text)
            : NSPredicate(format: "label == %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@",
                          text, text + "\n", text + ", ")
        let button = application.buttons.matching(predicate).firstMatch
        if button.exists { return button }
        return application.descendants(matching: .any).matching(predicate).firstMatch
    }

    private func tap(_ application: XCUIApplication, _ text: String, contains: Bool = false) {
        let element = labeled(application, text, contains: contains)
        reveal(element, in: application)
        XCTAssertTrue(element.isEnabled, "The requested shared UI action must be enabled")
        element.tap()
    }

    private func assertEvent(_ title: String, in application: XCUIApplication) {
        let event = application.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", title)
        ).firstMatch
        revealVisible(event, in: application)
        XCTAssertTrue(isVisible(event, in: application), "The marker event must be visible in the shared calendar")
    }

    private func isVisible(_ element: XCUIElement, in application: XCUIApplication) -> Bool {
        let frame = element.frame
        return frame.width > 0 && frame.height > 0 && frame.intersects(application.frame)
    }

    private func revealVisible(_ element: XCUIElement, in application: XCUIApplication) {
        for _ in 0..<8 {
            if element.exists && isVisible(element, in: application) { return }
            if element.exists {
                let targetY = element.frame.minY
                print("SYNC_E2E_SCROLL_VISIBLE target_y=\(targetY)")
                if targetY < application.frame.minY {
                    application.swipeDown()
                } else {
                    application.swipeUp()
                }
            } else {
                application.swipeUp()
            }
        }
        XCTAssertTrue(element.waitForExistence(timeout: 10), "The marker event must exist")
        XCTAssertTrue(isVisible(element, in: application), "The marker event must be visible after bounded scrolling")
    }

    private func reveal(_ element: XCUIElement, in application: XCUIApplication) {
        if application.keyboards.firstMatch.exists {
            // The invite field can leave both section headings outside the
            // viewport. Tap the padded background at the leading edge first;
            // ConnectPairScreen handles that tap by clearing focus. A visible
            // heading remains a useful fallback, while keyboard swipes are
            // unreliable on iOS.
            application.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.20)).tap()
            let headings = [
                labeled(application, "New couple"),
                labeled(application, "Join with a code")
            ]
            if application.keyboards.firstMatch.exists,
               let heading = headings.first(where: { $0.exists && $0.isHittable }) {
                heading.tap()
            }
            if application.keyboards.firstMatch.exists {
                application.keyboards.firstMatch.swipeDown()
            }
            waitUntil("The keyboard must dismiss before scrolling the shared form", timeout: 10) {
                !application.keyboards.firstMatch.exists
            }
        }
        for _ in 0..<8 {
            if element.exists && element.isHittable { return }
            if element.exists {
                let targetY = element.frame.minY
                print("SYNC_E2E_SCROLL target_y=\(targetY)")
                // After a relaunch Compose can restore the calendar list below
                // the first event. If the target is above the viewport, swipe
                // down to reveal it; otherwise swipe up toward a lower target.
                if targetY < 0 {
                    application.swipeDown()
                } else {
                    application.swipeUp()
                }
                continue
            }
            application.swipeUp()
        }
        XCTAssertTrue(element.waitForExistence(timeout: 10), "The shared UI element must exist")
        XCTAssertTrue(element.isHittable, "The shared UI element must be reachable after bounded scrolling")
    }

    private func scrollToTop(_ application: XCUIApplication) {
        let allSections = labeled(application, "All sections", contains: true)
        if allSections.waitForExistence(timeout: 5) && allSections.isHittable { return }
        for _ in 0..<4 {
            if allSections.exists && allSections.isHittable { return }
            application.swipeDown()
        }
    }

    private func waitUntil(_ message: String, timeout: TimeInterval, condition: @escaping () -> Bool) {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in condition() }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation], timeout: timeout), .completed, message)
    }

    private func checkpoint(_ name: String) {
        print("SYNC_E2E_CHECK " + name)
    }

    private func attachExchangeScreen(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
