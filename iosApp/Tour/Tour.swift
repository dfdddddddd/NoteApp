import Vision
import XCTest

/// What a tour through the app is made of. A tour does what a person would: it looks for a button by its name, presses
/// it, and looks whether what should happen can be seen. When a step fails, the tour says so, takes a picture and goes on
/// with the next one, so that one fault does not hide the others.
///
/// Every line that begins with TOUR is read by `iosApp/Tour/summary.py`, which also compares the buttons that were on the
/// screen at some time with those that were pressed.
class Tour: XCTestCase {
    struct Spot {
        let label: String, id: String, kind: XCUIElement.ElementType, frame: CGRect, value: String, on: Bool, enabled: Bool
        var middle: CGPoint { CGPoint(x: frame.midX, y: frame.midY) }
        var name: String { id.isEmpty ? label : id }
    }
    struct Wrong: Error, CustomStringConvertible { let description: String }

    let app = XCUIApplication(bundleIdentifier: "com.example.noteapp")
    private var doing = "start"
    private var wrong: [String] = []
    private var failures = 0
    private static var pictures = 0
    private var seen = Set<String>()
    private(set) var screen = CGRect.zero

    var part: String { String(describing: Swift.type(of: self)) }

    /// Without its note the rest of a test would only say again and again that there is none.
    private var stuck = false
    /// While the controls of one sheet are tried one by one, it stays open whatever happens.
    private var insideSheet = false

    override func setUp() { continueAfterFailure = true; stuck = false }

    /// What XCTest itself finds wrong belongs to the step that is being done.
    override func record(_ issue: XCTIssue) { wrong.append(issue.compactDescription) }

    override func tearDown() {
        say("END", "\(failures) failed")
        if failures > 0 { super.record(XCTIssue(type: .assertionFailure, compactDescription: "\(failures) steps of \(part) failed")) }
        app.terminate()
    }

    func say(_ what: String, _ words: String...) {
        print("TOUR \(what) | \(part) | " + words.map { $0.replacingOccurrences(of: "\n", with: " ") }.joined(separator: " | "))
    }

    func start(_ language: String = "en", clean: Bool = false) {
        // Given with the start, a language wins over the one chosen in the app. The simulator speaks English by itself.
        app.launchArguments = language == "en" ? [] : ["-AppleLanguages", "(\(language))"]
        app.launch()
        _ = app.wait(for: .runningForeground, timeout: 60)
        screen = app.windows.firstMatch.frame
        if screen.isEmpty { screen = CGRect(x: 0, y: 0, width: 1032, height: 1376) }
        // The tour for new people comes by itself, the first time only.
        let skip = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ OR label == %@", "Skip", "Přeskočit")).firstMatch
        if skip.waitForExistence(timeout: 4) { skip.tap() }
        pause(2)
    }

    // MARK: Steps

    func step(_ name: String, _ body: () throws -> Void) {
        if stuck { say("SKIPPED", name); return }
        doing = name
        wrong = []
        do { try body() } catch { wrong.append("\(error)") }
        if wrong.isEmpty { say("OK", name) } else {
            failures += 1
            say("FAILED", name, wrong.joined(separator: "; "))
            look("FAILED \(name)")
            // Each name once, and without the keyboard.
            var names: [String] = []
            for spot in spots() where spot.kind != .key && spot.label.count > 1 && !names.contains(spot.label) { names.append(spot.label) }
            say("THERE", names.suffix(60).joined(separator: " ¦ "))
            // A sheet or window left open would make every step after this one fail as well.
            if !insideSheet { clear() }
        }
    }

    func pause(_ seconds: Double = 0.6) { RunLoop.current.run(until: Date(timeIntervalSinceNow: seconds)) }

    /// Takes a picture that is kept, and notes which buttons are there.
    @discardableResult
    func look(_ name: String? = nil) -> UIImage {
        let shot = XCUIScreen.main.screenshot()
        Tour.pictures += 1
        // Written straight to the Mac's disk, which a simulated iPad can reach, and small enough for a log.
        if let folder = ProcessInfo.processInfo.environment["PICTURES"] {
            let name = String(format: "%@ %03d %@", part, Tour.pictures, name ?? doing).filter { $0.isLetter || $0.isNumber || " -_.".contains($0) }
            let size = CGSize(width: 620, height: 620 * shot.image.size.height / shot.image.size.width)
            let how = UIGraphicsImageRendererFormat(); how.scale = 1
            let small = UIGraphicsImageRenderer(size: size, format: how).image { _ in shot.image.draw(in: CGRect(origin: .zero, size: size)) }
            try? small.jpegData(compressionQuality: 0.5)?.write(to: URL(fileURLWithPath: "\(folder)/\(name.prefix(110)).jpg"))
        }
        note(spots())
        return shot.image
    }

    // MARK: What is on the screen

    func spots() -> [Spot] {
        for _ in 0..<3 {
            if let whole = try? app.snapshot() {
                var all: [Spot] = []
                func walk(_ one: XCUIElementSnapshot) {
                    let value = one.value.map { "\($0)" } ?? ""
                    all.append(Spot(label: one.label, id: one.identifier, kind: one.elementType, frame: one.frame, value: value, on: one.isSelected, enabled: one.isEnabled))
                    one.children.forEach(walk)
                }
                walk(whole)
                return all
            }
            pause(0.5)
        }
        return []
    }

    static let pressable: Set<XCUIElement.ElementType> = [.button, .switch, .slider, .toggle, .checkBox, .radioButton, .tab, .menuItem, .textField, .secureTextField, .textView]

    private func note(_ all: [Spot]) {
        for spot in all where Tour.pressable.contains(spot.kind) && spot.frame.width > 1 && !spot.name.isEmpty {
            let line = "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)"
            if seen.insert(line).inserted { say("SEEN", line) }
        }
    }

    private func fits(_ spot: Spot, _ name: String) -> Bool { spot.id == name || spot.label == name }

    private func canBeSeen(_ spot: Spot) -> Bool {
        spot.frame.width > 2 && spot.frame.height > 2 && screen.insetBy(dx: -1, dy: -1).contains(spot.middle)
    }

    /// The one in front, when there are several: what was opened last comes last.
    func find(_ name: String, in given: [Spot]? = nil) -> Spot? {
        let all = (given ?? spots()).filter(canBeSeen)
        return all.last { fits($0, name) && Tour.pressable.contains($0.kind) }
            ?? all.last { fits($0, name) }
            ?? all.last { ($0.label.hasPrefix(name) || $0.id.hasPrefix(name)) && Tour.pressable.contains($0.kind) }
            ?? all.last { $0.label.hasPrefix(name) || $0.id.hasPrefix(name) }
    }

    func isThere(_ name: String) -> Bool { find(name) != nil }

    /// Only what is called exactly this: “Close” and not “Close tab”.
    func exactly(_ name: String) -> Spot? { spots().last { canBeSeen($0) && fits($0, name) } }

    /// Something whose name has these words in it.
    func seePart(_ words: String, within seconds: Double = 8) throws {
        let until = Date(timeIntervalSinceNow: seconds)
        repeat {
            if spots().contains(where: { canBeSeen($0) && $0.label.contains(words) }) { return }
            pause(0.3)
        } while Date() < until
        throw Wrong(description: "nothing on the screen says “\(words)”")
    }

    // MARK: The system's own windows

    /// The words that can be read on the screen, and where they are. The windows for files, photos and sharing belong to
    /// other programs, and what is in them cannot be asked for by name.
    func read() -> [(words: String, frame: CGRect)] {
        guard let picture = XCUIScreen.main.screenshot().image.cgImage else { return [] }
        let asked = VNRecognizeTextRequest()
        asked.usesLanguageCorrection = false
        for level in [VNRequestTextRecognitionLevel.accurate, .fast] {
            asked.recognitionLevel = level
            do { try VNImageRequestHandler(cgImage: picture).perform([asked]) } catch { say("COUNT", "reading the screen", "\(error)"); continue }
            let found = (asked.results ?? []).compactMap { one -> (words: String, frame: CGRect)? in
                guard let best = one.topCandidates(1).first else { return nil }
                let b = one.boundingBox
                return (best.string, CGRect(x: b.minX * screen.width, y: (1 - b.maxY) * screen.height, width: b.width * screen.width, height: b.height * screen.height))
            }
            if !found.isEmpty { return found }
        }
        return []
    }

    /// Presses words that can be read in a window of the system. With `right`, only in the part beside its list of places.
    @discardableResult
    func press(_ words: String, right: Bool = false, icon: Bool = false, within seconds: Double = 6) -> Bool {
        let until = Date(timeIntervalSinceNow: seconds)
        repeat {
            let found = read().filter { $0.words.lowercased().hasPrefix(words.lowercased()) && (!right || $0.frame.midX > screen.width * 0.45) }
            if let one = found.last {
                say("PRESSED", "0 | system | \(one.words)", doing)
                // A file is opened by its picture, which stands above the name.
                touch(CGPoint(x: one.frame.midX, y: one.frame.midY - (icon ? 45 : 0))); pause(1.2)
                return true
            }
            pause(0.5)
        } while Date() < until
        return false
    }

    /// Goes to the app's own folder in the system's window for files, and on to `folder` in it.
    func openAppFolder(_ folder: String? = nil) throws {
        pause(2)
        // Where it stands on the 13-inch iPad, should the words not be readable.
        if !press("On My iPad") { touch(CGPoint(x: 243, y: 641)); pause(1.5) }
        look("on this iPad")
        if !press("NoteApp", right: true) { say("COUNT", "to be read", read().map(\.words).joined(separator: " ¦ ")); throw Wrong(description: "the app has no folder in Files") }
        look("the app's folder")
        if let folder, !press(folder, right: true, icon: true) { throw Wrong(description: "there is no folder “\(folder)”") }
    }

    /// Chooses one of the files the tour brought along.
    func choose(_ file: String) throws {
        try openAppFolder("Test files")
        look("the files")
        let name = String(file.split(separator: ".")[0])
        guard press(name, right: true, icon: true) else { throw Wrong(description: "“\(file)” is not among the files") }
        pause(2)
        // A slow Mac shows the files before they can be pressed.
        for _ in 0..<2 where read().contains(where: { $0.words == name }) && read().contains(where: { $0.words == "On My iPad" }) {
            _ = press(name, right: true, icon: true, within: 1); pause(3)
        }
        if read().contains(where: { $0.words == "Open" }) { press("Open", right: true) }
        pause(3)
    }

    /// Closes the system's window for sharing, by pressing beside it, or for files, by its cross.
    func leaveSystemWindow() {
        for _ in 0..<3 {
            if let close = exactly("header.closeButton") ?? exactly("Close") ?? exactly("Cancel") { touch(close.middle) }
            else { touch(CGPoint(x: screen.width * 0.12, y: screen.height * 0.5)) }
            pause(1)
            if !spots().contains(where: { $0.label == "dismiss popup" || $0.id == "PopoverDismissRegion" || $0.id == "header.closeButton" }) { return }
        }
        app.terminate(); start()
    }

    @discardableResult
    func see(_ name: String, within seconds: Double = 8) throws -> Spot {
        let until = Date(timeIntervalSinceNow: seconds)
        repeat {
            if let spot = find(name) { return spot }
            pause(0.3)
        } while Date() < until
        throw Wrong(description: "“\(name)” is not on the screen")
    }

    func gone(_ name: String, within seconds: Double = 8) throws {
        let until = Date(timeIntervalSinceNow: seconds)
        repeat {
            if find(name) == nil { return }
            pause(0.3)
        } while Date() < until
        throw Wrong(description: "“\(name)” is still on the screen")
    }

    func check(_ good: Bool, _ otherwise: String) throws { if !good { throw Wrong(description: otherwise) } }

    // MARK: Doing things

    func touch(_ point: CGPoint) {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: point.x, dy: point.y)).tap()
        pause()
    }

    /// Presses what is called `name`. When it is not to be seen, `area` is pushed up and then down to look for it.
    @discardableResult
    func tap(_ name: String, scrolling area: CGRect? = nil, within seconds: Double = 6) throws -> Spot {
        let spot = try reach(name, scrolling: area, within: seconds)
        note([spot])
        say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing)
        if !spot.enabled { throw Wrong(description: "“\(name)” cannot be pressed") }
        touch(spot.middle)
        return spot
    }

    func reach(_ name: String, scrolling area: CGRect?, within seconds: Double = 6) throws -> Spot {
        guard let area else { return try see(name, within: seconds) }
        if let spot = try? see(name, within: 1.5) { return spot }
        for up in [true, false] {
            for _ in 0..<(up ? 7 : 14) {
                push(area, up: up)
                if let spot = find(name) {
                    pause(0.4)
                    return find(name) ?? spot
                }
            }
        }
        throw Wrong(description: "“\(name)” is not on the screen, also not further up or down")
    }

    func push(_ area: CGRect, up: Bool) {
        let x = area.midX
        let from = CGPoint(x: x, y: up ? area.minY + area.height * 0.8 : area.minY + area.height * 0.2)
        let to = CGPoint(x: x, y: up ? area.minY + area.height * 0.35 : area.minY + area.height * 0.65)
        try? draw([from, to], seconds: 0.35, hold: 0.15)
        pause(0.4)
    }

    /// The part of the screen where a window or a sheet in the middle is.
    var middleOfScreen: CGRect { CGRect(x: screen.width * 0.3, y: screen.height * 0.35, width: screen.width * 0.4, height: screen.height * 0.35) }

    func hold(_ name: String, seconds: Double = 1.2) throws {
        let spot = try see(name)
        say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing + " (held)")
        try draw([spot.middle, spot.middle], seconds: 0.1, hold: seconds)
        pause()
    }

    func type(_ words: String, into name: String, instead: Bool = false, scrolling area: CGRect? = nil) throws {
        let spot = try tap(name, scrolling: area)
        // A window moves up when the keyboard comes, so a field is known by its place among those above and below it.
        func column() -> [Spot] { spots().filter { $0.kind == spot.kind && abs($0.frame.midX - spot.frame.midX) < 40 }.sorted { $0.frame.minY < $1.frame.minY } }
        pause(0.8)
        let all = column()
        let place = spot.id.isEmpty ? all.firstIndex { $0.label == spot.label } : all.firstIndex { $0.id == spot.id }
        func now() -> Spot? { let all = column(); return place.flatMap { $0 < all.count ? all[$0] : nil } }
        if instead {
            app.typeKey("a", modifierFlags: .command); pause(0.3)
            app.typeText(XCUIKeyboardKey.delete.rawValue); pause(0.3)
            if let left = now()?.value, !left.isEmpty, left != spot.label {
                say("COUNT", "command and A left", left)
                if let field = now() { touch(CGPoint(x: field.frame.maxX - 12, y: field.frame.midY)) }
                app.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: left.count + 1))
            }
        }
        app.typeText(words)
        pause()
        // All of it has to arrive: a letter that is typed and not there is a fault.
        let until = Date(timeIntervalSinceNow: 5)
        var there = ""
        repeat {
            guard let field = now(), !field.value.isEmpty else { return }
            there = field.value
            if there.lowercased().contains(words.lowercased()) || spot.kind == .secureTextField || there.allSatisfy({ $0 == "•" }) { return }
            pause(0.3)
        } while Date() < until
        throw Wrong(description: "“\(words)” was typed and “\(there)” is there")
    }

    /// Moves the slider called `name` to a place between 0 and 1, and sees that its value is another one.
    func slide(_ name: String, to place: Double, scrolling area: CGRect? = nil) throws {
        let spot = try reach(name, scrolling: area)
        note([spot])
        say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing)
        let at = CGPoint(x: spot.frame.minX + 8 + (spot.frame.width - 16) * place, y: spot.frame.midY)
        try draw([spot.middle, at], seconds: 0.4, hold: 0.1)
        pause()
        touch(at)
        let after = find(name)
        if let after, after.value == spot.value { throw Wrong(description: "the slider “\(name)” stayed at \(spot.value)") }
    }

    func draw(_ points: [CGPoint], seconds: Double = 0.6, hold: Double = 0) throws { try drawAll([points], seconds: seconds, hold: hold) }

    func drawAll(_ paths: [[CGPoint]], seconds: Double = 0.6, hold: Double = 0) throws {
        if let said = Fingers.draw(paths.map { $0.map(NSValue.init(cgPoint:)) }, seconds: seconds, hold: hold) { throw Wrong(description: said) }
        pause(0.4)
    }

    // MARK: Paper

    /// The paper that can be seen, away from bars and menus.
    var paper: CGRect {
        let whole = spots().last { $0.id == "note-canvas" }?.frame ?? screen
        return whole.intersection(screen).insetBy(dx: 0, dy: 0)
    }

    /// A place on the paper, from 0 to 1 each way.
    func at(_ x: Double, _ y: Double) -> CGPoint { let p = paper; return CGPoint(x: p.minX + p.width * x, y: p.minY + p.height * y) }

    func wave(from: CGPoint, to: CGPoint, height: Double = 14, waves: Double = 3) -> [CGPoint] {
        (0...40).map { i in
            let t = Double(i) / 40
            return CGPoint(x: from.x + (to.x - from.x) * t, y: from.y + (to.y - from.y) * t + sin(t * waves * 2 * .pi) * height)
        }
    }

    func loop(_ rect: CGRect) -> [CGPoint] {
        (0...48).map { i in
            let a = Double(i) / 48 * 2 * .pi - .pi / 2
            return CGPoint(x: rect.midX + cos(a) * rect.width / 2 * 1.15, y: rect.midY + sin(a) * rect.height / 2 * 1.15)
        }
    }

    /// The grey of every dot in this part of the screen, one dot for each point.
    func dots(_ rect: CGRect) -> [UInt8] {
        guard let whole = XCUIScreen.main.screenshot().image.cgImage else { return [] }
        let scale = Double(whole.width) / screen.width
        guard let part = whole.cropping(to: CGRect(x: rect.minX * scale, y: rect.minY * scale, width: rect.width * scale, height: rect.height * scale)) else { return [] }
        let width = Int(rect.width), height = Int(rect.height)
        var dots = [UInt8](repeating: 255, count: width * height * 4)
        dots.withUnsafeMutableBytes { bytes in
            CGContext(data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)?
                .draw(part, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        return dots
    }

    /// How light a part of the screen is, from 0 to 1.
    func lightness(_ rect: CGRect) -> Double {
        let all = dots(rect)
        var sum = 0
        for i in stride(from: 0, to: all.count - 3, by: 4) { sum += Int(all[i]) + Int(all[i + 1]) + Int(all[i + 2]) }
        return all.isEmpty ? 0 : Double(sum) / Double(all.count / 4 * 765)
    }

    /// How many dots are different now from what they were.
    func different(_ before: [UInt8], _ after: [UInt8]) -> Int {
        guard before.count == after.count else { return Int.max }
        var count = 0
        for i in stride(from: 0, to: before.count - 3, by: 4) {
            if abs(Int(before[i]) - Int(after[i])) + abs(Int(before[i + 1]) - Int(after[i + 1])) + abs(Int(before[i + 2]) - Int(after[i + 2])) > 60 { count += 1 }
        }
        return count
    }

    /// Does something, and sees that this part of the screen (or the paper) looks different afterwards.
    func changes(_ rect: CGRect? = nil, atLeast: Int = 40, _ body: () throws -> Void) throws {
        let part = rect ?? paperMiddle
        let before = dots(part)
        try body()
        pause(0.5)
        // A slow Mac may need a while; how long is said, for slowness is worth knowing as well.
        let begun = Date()
        var count = different(before, dots(part))
        while count < atLeast, Date().timeIntervalSince(begun) < 5 { pause(0.4); count = different(before, dots(part)) }
        let took = Date().timeIntervalSince(begun)
        if took > 0.8, count >= atLeast { say("COUNT", "slow", doing, String(format: "%.1f s", took)) }
        if count < atLeast { throw Wrong(description: "nothing changed on the screen (\(count) dots)") }
    }

    /// Does something, and sees that this part of the screen looks as it did.
    func stays(_ rect: CGRect? = nil, atMost: Int = 40, _ body: () throws -> Void) throws {
        let part = rect ?? paperMiddle
        let before = dots(part)
        try body()
        pause(0.7)
        let count = different(before, dots(part))
        if count > atMost { throw Wrong(description: "it should look as before, and \(count) dots are different") }
    }

    var paperMiddle: CGRect { let p = paper; return CGRect(x: p.minX + p.width * 0.12, y: p.minY + p.height * 0.12, width: p.width * 0.76, height: p.height * 0.68).integral }

    // MARK: Ways that are gone often

    /// Closes menus, sheets and windows until the library or a note is all there is.
    func clear() {
        for _ in 0..<4 {
            let all = spots()
            if let no = ["Cancel", "Close search", "Clear selection", "Done typing"].compactMap({ find($0, in: all) }).first { touch(no.middle); continue }
            if all.contains(where: { $0.label == "Close sheet" || $0.label == "Dismiss" || $0.id == "PopoverDismissRegion" }) {
                touch(CGPoint(x: screen.width / 2, y: 40)); continue
            }
            return
        }
    }

    func library() throws {
        clear()
        if isThere("library-menu") { return }
        for _ in 0..<3 {
            if let tab = find("tab-library") ?? find("Back") { touch(tab.middle) }
            pause(1)
            if isThere("library-menu") { return }
        }
        app.terminate()
        start()
        if let tab = find("tab-library") { touch(tab.middle); pause(1) }
        _ = try see("library-menu", within: 15)
    }

    /// Makes a note of a name and leaves it open.
    func newNote(_ name: String, _ choices: [String] = []) throws {
        stuck = true
        try library()
        if !isThere("New note") { try tap("library-scope-all") }
        try tap("New note")
        _ = try see("Create")
        // Before the name is typed: with the keyboard there is little room left in the window.
        for choice in choices { try tap(choice, scrolling: middleOfScreen) }
        if !choices.isEmpty { look("choices for \(name)") }
        for _ in 0..<6 where !isThere("Name") { push(middleOfScreen, up: false) }
        try type(name, into: "Name")
        try tap("Create")
        _ = try see("Lasso select", within: 15)
        pause(1)
        stuck = false
    }

    func noteMenu(_ entry: String) throws {
        try tap("Note menu")
        try tap(entry, scrolling: CGRect(x: screen.width - 260, y: 120, width: 200, height: screen.height * 0.6))
    }

    func insert(_ entry: String) throws {
        try tap("editor-insert")
        // Until the menu stands still.
        pause(0.8)
        try tap(entry, scrolling: CGRect(x: screen.width - 300, y: 120, width: 200, height: screen.height * 0.6))
    }

    /// Closes a sheet by pressing beside it.
    func closeSheet() { touch(CGPoint(x: screen.width / 2, y: 44)); pause(0.5) }

    /// Operates every switch, choice and slider in a part of the screen, and looks whether each one does something.
    /// Switches are put back afterwards; of the choices, the one that was chosen is.
    func tryAll(_ where_: String, in area: CGRect, except given: [String] = [], pushes: Int = 6) {
        insideSheet = true
        defer { insideSheet = false }
        // The colour of one's own is chosen by changing it, not by opening it.
        let except = given + ["Close sheet", "Drag handle", "paper-colour-own"]
        var done = Set<String>()
        for round in 0...pushes {
            let all = spots().filter { canBeSeen($0) && area.contains($0.middle) && !$0.name.isEmpty && $0.frame.height >= 20 && $0.frame.maxY < screen.height - 16 }
            note(all)
            var chosen: [Spot] = []
            for spot in all where !except.contains(where: { spot.label.hasPrefix($0) || spot.id.hasPrefix($0) }) {
                let key = "\(spot.kind.rawValue)|\(spot.id)|\(spot.label.prefix(24))|\(Int(spot.frame.minX))"
                let isChoice = [.radioButton, .tab, .button].contains(spot.kind) && all.contains { $0.on && $0.kind == spot.kind && abs($0.frame.midY - spot.frame.midY) < 60 }
                if [.switch, .toggle, .checkBox].contains(spot.kind), done.insert(key).inserted, spot.enabled {
                    step("\(where_): switch “\(spot.label.prefix(60))”") {
                        say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing)
                        // A choice tried before can have moved it: a larger preview takes more room.
                        guard let here = spots().first(where: { $0.id == spot.id && $0.label.prefix(24) == spot.label.prefix(24) && $0.kind == spot.kind }) else { say("COUNT", "went away", spot.label); return }
                        touch(here.middle)
                        let now = spots().first { $0.id == spot.id && $0.label.prefix(24) == spot.label.prefix(24) && $0.kind == spot.kind }
                        try check(now == nil || now!.value != here.value || now!.on != here.on, "the switch stayed at “\(spot.value)”")
                        look()
                        if let now { touch(now.middle) }
                    }
                } else if spot.kind == .slider, done.insert(key).inserted, spot.enabled {
                    step("\(where_): slider “\(spot.label.prefix(60))”") {
                        say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing)
                        for place in [0.85, 0.3] { touch(CGPoint(x: spot.frame.minX + spot.frame.width * place, y: spot.frame.midY)) }
                        let now = spots().last { $0.kind == .slider && abs($0.frame.midY - spot.frame.midY) < 30 && abs($0.frame.minX - spot.frame.minX) < 30 }
                        try check(now == nil || now!.value != spot.value, "the slider stayed at “\(spot.value)”")
                        look()
                    }
                } else if isChoice {
                    if spot.on { chosen.append(spot) }
                    if !spot.on, done.insert(key).inserted, spot.enabled {
                        step("\(where_): choice “\(spot.label.prefix(60))”") {
                            say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", doing)
                            // Another choice can take it away, as an endless page has no landscape.
                            guard let here = find(spot.id.isEmpty ? spot.label : spot.id) else { say("COUNT", "went away", spot.label); return }
                            touch(here.middle)
                            var now = find(spot.id.isEmpty ? spot.label : spot.id)
                            // Half under the edge of its window: bring it up and press again.
                            if let first = now, !first.on { push(area, up: true); if let again = find(spot.id.isEmpty ? spot.label : spot.id) { touch(again.middle) }; now = find(spot.id.isEmpty ? spot.label : spot.id) }
                            try check(now == nil || now!.on, "it was pressed and is not the chosen one")
                            look()
                        }
                    }
                }
            }
            for spot in chosen { if let back = find(spot.id.isEmpty ? spot.label : spot.id) { touch(back.middle) } }
            if round < pushes {
                let before = dots(area.integral)
                push(area, up: true)
                if different(before, dots(area.integral)) < 200 { break }
            }
        }
    }
}
