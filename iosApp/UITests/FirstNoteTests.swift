import XCTest

/// Starts the real app, makes a note, writes a line, and finds the line again after the app was ended.
/// The pictures are kept with the results. What is checked is what can be seen, not that nothing went wrong.
final class FirstNoteTests: XCTestCase {
    private let app = XCUIApplication()

    @discardableResult
    private func picture(_ name: String) -> XCUIScreenshot {
        let shot = XCUIScreen.main.screenshot()
        let kept = XCTAttachment(screenshot: shot)
        kept.name = name
        kept.lifetime = .keepAlways
        add(kept)
        return shot
    }

    /// Something on the screen that is called, or begins with, `name`. When it is not there, what is there is said.
    private func thing(_ name: String, within seconds: TimeInterval = 20) throws -> XCUIElement {
        let found = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
        if !found.waitForExistence(timeout: seconds) {
            picture("without \(name)")
            print(app.debugDescription)
            throw NSError(domain: "there is no \(name) on the screen", code: 1)
        }
        return found
    }

    /// How many dark dots there are in the middle of the paper.
    private func ink(_ shot: XCUIScreenshot) throws -> Int {
        let whole = try XCTUnwrap(shot.image.cgImage)
        let part = CGRect(x: Double(whole.width) * 0.3, y: Double(whole.height) * 0.45,
                          width: Double(whole.width) * 0.4, height: Double(whole.height) * 0.2)
        let middle = try XCTUnwrap(whole.cropping(to: part))
        var dots = [UInt8](repeating: 255, count: middle.width * middle.height)
        dots.withUnsafeMutableBytes { bytes in
            CGContext(data: bytes.baseAddress, width: middle.width, height: middle.height, bitsPerComponent: 8, bytesPerRow: middle.width,
                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)?
                .draw(middle, in: CGRect(x: 0, y: 0, width: middle.width, height: middle.height))
        }
        return dots.filter { $0 < 110 }.count
    }

    func testALineIsStillThereAfterTheAppWasEnded() throws {
        continueAfterFailure = false
        app.launchArguments = ["-AppleLanguages", "(en)"]
        app.launch()
        // The tour comes by itself the first time, and not again.
        let skip = try thing("Skip", within: 60)
        picture("0 tour")
        skip.tap()
        let make = try thing("New note", within: 60)
        picture("1 library")
        make.tap()
        try thing("Create").tap()
        // In the bar above the paper: the tools below can be wider than the screen, and then not all are seen.
        _ = try thing("Note menu")
        sleep(2)
        let empty = try ink(picture("2 empty note"))

        let paper = app.windows.firstMatch
        paper.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: paper.coordinate(withNormalizedOffset: CGVector(dx: 0.65, dy: 0.6)))
        sleep(2)
        let written = try ink(picture("3 a line"))
        print("dark dots: \(empty) before, \(written) after the line")
        XCTAssertGreaterThan(written, empty + 200, "the line cannot be seen")

        XCUIDevice.shared.press(.home)
        sleep(3)
        app.activate()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20))
        sleep(3)
        XCTAssertGreaterThan(try ink(picture("4 back again")), empty + 200, "the line went when the app was left")

        app.terminate()
        app.launch()
        sleep(5)
        if try ink(picture("5 started again")) < empty + 200 {
            try thing("Untitled note").tap()
            sleep(4)
        }
        let kept = try ink(picture("6 the note again"))
        print("dark dots: \(kept) after the app was ended")
        XCTAssertGreaterThan(kept, empty + 200, "the line was not kept")
    }
}
