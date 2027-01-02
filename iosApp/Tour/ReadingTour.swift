import XCTest

/// Reading handwriting, from the lasso to the typed text, the languages in the settings, and finding what was read. A simulated iPad on a
/// newer Mac has a stand-in for Google's reader: it reads every line as "standin" and the number of its strokes, and has no German.
final class ReadingTour: Tour {
    private var page: CGRect { CGRect(x: 290, y: 90, width: screen.width - 300, height: screen.height - 130) }

    /// H, I and T: six strokes, big enough for a hand.
    private func write(at place: CGPoint) throws {
        func line(_ x: Double, _ y: Double, _ toX: Double, _ toY: Double) throws {
            try draw([CGPoint(x: place.x + x, y: place.y + y), CGPoint(x: place.x + (x + toX) / 2, y: place.y + (y + toY) / 2), CGPoint(x: place.x + toX, y: place.y + toY)], seconds: 0.2)
        }
        try line(0, 0, 0, 44); try line(26, 0, 26, 44); try line(0, 22, 26, 22)
        try line(44, 0, 44, 44)
        try line(60, 0, 92, 0); try line(76, 0, 76, 44)
    }

    private func select(_ place: CGPoint) throws {
        try tap("Lasso select")
        if isThere("Just touch") { closeSheet() }
        try draw(loop(CGRect(x: place.x - 30, y: place.y - 30, width: 160, height: 110)), seconds: 1.2)
        _ = try see("Delete selection")
    }

    private func handwritingSettings() throws {
        if !isThere("settings-section-LOOK") { try library(); try tap("Settings") }
        try tap("settings-section-HANDWRITING"); pause(1)
    }

    /// What the line under a language says.
    private func says(_ language: String, _ words: String, within seconds: Double = 8) throws {
        let until = Date(timeIntervalSinceNow: seconds)
        repeat {
            if spots().contains(where: { ($0.id == "recognition-status-\(language)" || $0.id == "recognition-language-\(language)") && ($0.label + $0.value).contains(words) }) { return }
            pause(0.4)
        } while Date() < until
        throw Wrong(description: "\(language) does not say “\(words)”")
    }

    func test1Read() throws {
        start()
        let first = CGPoint(x: 300, y: 420), second = CGPoint(x: 300, y: 620)
        step("write two words") { try newNote("Reading", ["Blank"]); try write(at: first); try write(at: second); look() }
        step("select one and have it read") {
            try select(first)
            try tap("More for the selection"); look(); try tap("type-writing")
            let field = try see("type-writing-field", within: 15); look()
            try check(field.value.contains("standin 6"), "what was read is “\(field.value)”")
        }
        step("leave it as it is") { try tap("Cancel"); pause(0.6); try check(!isThere("type-writing-field"), "the window is still there"); _ = try see("Delete selection") }
        step("put it right, and in place of the writing") {
            clear(); try select(first); try tap("More for the selection"); try tap("type-writing")
            _ = try see("type-writing-field", within: 15)
            try type("Typed by hand", into: "type-writing-field", instead: true)
            try tap("type-writing-done"); pause(1); look()
            try check(!isThere("type-writing-field"), "the window is still there")
        }
        step("undo brings the writing back") { clear(); try changes(CGRect(x: first.x - 40, y: first.y - 40, width: 260, height: 130), atLeast: 10) { try tap("Undo") }; look() }
        step("keep the writing and put the text below") {
            clear(); try select(second); try tap("More for the selection"); try tap("type-writing")
            _ = try see("type-writing-field", within: 15)
            try tap("type-writing-keep"); look(); try tap("type-writing-done"); pause(1); look(); clear()
        }
        step("read the whole note now") { try noteMenu("Read handwriting now"); try seePart("standin"); look() }
        step("found in the library by what was read") {
            try library(); try tap("library-search-open"); app.typeText("standin"); pause(3); look()
            _ = try see("Reading"); try check(!isThere("library-search-empty"), "nothing was found"); try tap("Close search")
        }
    }

    func test2Languages() throws {
        start()
        step("the languages") { try handwritingSettings(); look(); for one in ["en", "cs", "de", "sk"] { _ = try see("recognition-language-\(one)") } }
        step("Czech is fetched when it is chosen") { try tap("recognition-language-cs", scrolling: page); try says("cs", "On this device"); look() }
        step("Slovak is fetched and removed") {
            try tap("recognition-download-sk", scrolling: page); try says("sk", "On this device"); look()
            try tap("recognition-delete-sk", scrolling: page); try says("sk", "Not downloaded")
        }
        step("a download that fails says so, and nothing of Google Play") {
            try tap("recognition-download-de", scrolling: page); try says("de", "failed"); look()
            try check(!spots().contains { $0.label.contains("Google Play") }, "it speaks of Google Play")
        }
        step("back to English") { try tap("recognition-language-en", scrolling: page); try says("en", "On this device"); look() }
    }
}
