import XCTest

/// Every section of the settings and every control in it, tabs and panes, the dark look, Czech, and lying on its side.
final class SettingsTour: Tour {
    private var page: CGRect { CGRect(x: 290, y: 90, width: screen.width - 300, height: screen.height - 130) }

    private func settings(_ section: String) throws {
        if !isThere("settings-section-LOOK") { try library(); try tap("Settings") }
        try tap("settings-section-\(section)"); pause(0.6)
    }

    func test1Sections() throws {
        start()
        step("open the settings") { try library(); try tap("Settings"); look() }
        for section in ["LOOK", "LIBRARY", "DRAWING", "GESTURES", "NEW_NOTES", "HANDWRITING"] {
            step("section \(section)") { try settings(section); look() }
            // The language is tried apart: with another one the names of all buttons change.
            tryAll("settings \(section)", in: page, except: ["Čeština", "English", "Same as the device", "Back", "settings-open"], pushes: 5)
        }
        step("search the settings") {
            try type("dark", into: "settings-search"); pause(1); look(); try tap("Clear search"); try type("zzz", into: "settings-search"); _ = try see("No setting like that"); try tap("Clear search"); app.typeText("\n"); pause(1)
        }
        step("tap the version seven times") { try settings("ABOUT"); look(); for _ in 0..<7 { touch(try see("settings-version").middle) }; _ = try see("settings-section-ABOUT") }
        step("storage") { try settings("STORAGE"); look() }
        tryAll("settings STORAGE", in: page, pushes: 0)
    }

    func test2Special() throws {
        start()
        step("time spent on notes") { try settings("TIME"); try tap("settings-open-stats"); pause(1); look() }
        for period in ["30 days", "All time", "7 days"] { step("time: \(period)") { try tap(period); look() } }
        step("leave the times") { try tap("Back"); _ = try see("settings-section-TIME") }
        step("handwriting samples") { try settings("HANDWRITING"); try tap("settings-open-math-samples", scrolling: page); pause(1); look() }
        step("write a sample") { let pad = try see("math-pad").frame; try draw([CGPoint(x: pad.midX - 80, y: pad.midY - 60), CGPoint(x: pad.midX + 80, y: pad.midY + 60)]); look() }
        for tag in ["math-undo", "math-clear", "math-next", "math-previous", "math-more"] { step(tag) { try tap(tag); look() } }
        step("leave the samples") { touch(CGPoint(x: 300, y: screen.height - 60)); try tap("Back"); _ = try see("settings-section-LOOK") }
        step("AI helper") { try settings("ASSISTANT"); look() }
        step("own computer") { try tap("assistant-kind-OWN_COMPUTER"); look(); try type("192.168.1.20", into: "assistant-address"); look() }
        step("how to set it up") { try tap("assistant-help"); pause(1); look() }
        for tag in ["help-program-", "help-system-"] {
            step("help: every \(tag)") { for choice in spots().filter({ $0.id.hasPrefix(tag) }) { try tap(choice.id); look("help \(choice.label)") } }
        }
        step("close the help") { closeSheet(); _ = try see("assistant-kind-OWN_COMPUTER") }
        step("add a provider") {
            try tap("assistant-add", scrolling: page); look()
            let known = spots().filter { $0.id.hasPrefix("assistant-known-") }
            say("COUNT", "providers", known.map(\.label).joined(separator: ", "))
            guard let first = known.first else { throw Wrong(description: "no providers are offered") }
            try tap(first.id); pause(1); look(); try tap("assistant-remove", scrolling: page); look(); try tap("assistant-remove-yes")
        }
        step("nobody answers") { try tap("Nobody", scrolling: page); look() }
        step("sync") { try settings("SYNC"); look() }
        step("a NAS that is not there") {
            try tap("Use your own NAS", scrolling: page); _ = try see("nas-address"); look()
            try type("https://127.0.0.1:1", into: "nas-address"); try type("tester", into: "nas-user"); try type("secret", into: "nas-password"); look()
            try tap("nas-connect"); _ = try see("nas-trouble", within: 40); look(); try tap("Cancel")
        }
        tryAll("settings SYNC", in: page, except: ["Google", "OneDrive", "Use your own", "Scan or", "Add a device"], pushes: 3)
        step("join a device") { try settings("SYNC"); try tap("device-join", scrolling: page); look(); try type("ABCD-EFGH-JKLM", into: "together-join-field"); if let field = find("together-name"), field.value.isEmpty { try type("Tester", into: "together-name") }; look(); try tap("together-join"); pause(4); look(); clear() }
        step("locked notes") { try settings("LOCK"); look() }
    }

    func test3Together() throws {
        start()
        step("write together") { try newNote("Together", ["Blank"]); try noteMenu("Write together"); pause(1); look() }
        step("with a server that is not there") {
            if isThere("together-use-server") { try tap("together-use-server") }
            try type("127.0.0.1", into: "together-server"); try type("secret", into: "together-password"); look()
            if let field = find("together-name"), field.value.isEmpty { try type("Tester", into: "together-name") }
            try tap("together-begin"); pause(4); look()
        }
        step("copy the invitation") { try tap("Copy invitation", scrolling: middleOfScreen) }
        step("stop writing together") { try tap("together-end", scrolling: middleOfScreen); pause(1); look() }
        step("join with an invitation, from the library") { try library(); try tap("library-menu"); try tap("library-join"); look(); clear() }
        step("AI helper in a note, when somebody answers") {
            try settings("ASSISTANT"); try tap("assistant-kind-OWN_COMPUTER"); look(); try tap("Back")
            try tap("Together"); pause(1); try tap("Note menu"); look(); touch(at(0.2, 0.8))
        }
    }

    func test4TabsAndPanes() throws {
        start()
        step("three notes in tabs") { for name in ["Tab one", "Tab two", "Tab three"] { try newNote(name, ["Blank"]); try draw(wave(from: at(0.3, 0.3), to: at(0.6, 0.3))) }; look() }
        step("menu of a tab") { try hold("Tab three"); look(); try tap("Move left"); look() }
        step("move it right") { try hold("Tab three"); try tap("Move right") }
        step("all open notes") { try tap("tabs-open-notes"); look(); try tap("Tab one"); pause(1); look() }
        step("a new tab") { try tap("New tab"); look(); clear() }
        step("split beside") { try tap("Pane options"); look(); try tap("Split beside"); pause(1.5); look() }
        step("write in both panes") {
            let width = screen.width
            try changes(CGRect(x: 60, y: 600, width: width * 0.35, height: 100)) { try draw(wave(from: CGPoint(x: 80, y: 650), to: CGPoint(x: width * 0.35, y: 650))) }
            try changes(CGRect(x: width * 0.6, y: 600, width: width * 0.35, height: 100)) { try draw(wave(from: CGPoint(x: width * 0.62, y: 650), to: CGPoint(x: width * 0.92, y: 650))) }
            look()
        }
        step("move the line between the panes") {
            guard let line = spots().last(where: { $0.label == "Line between the two panes" }) else { throw Wrong(description: "there is no line between the panes") }
            say("COUNT", "the line between the panes", "\(line.frame)")
            try changes(CGRect(x: 0, y: 200, width: screen.width, height: 800)) { try draw([line.middle, CGPoint(x: line.frame.midX + 130, y: line.frame.midY)], seconds: 0.8) }; look()
        }
        step("move a tab to the other pane") { guard let tab = spots().first(where: { $0.label.hasPrefix("Tab") && $0.frame.minY < 120 }) else { throw Wrong(description: "no tabs") }; try draw([tab.middle, tab.middle], seconds: 0.1, hold: 1.2); look(); if isThere("Move to pane") { try tap("Move to pane") } else { clear() }; look() }
        step("close the pane") { try tap("Pane options"); try tap("Close pane"); pause(1); look() }
        step("split below") { try tap("Pane options"); try tap("Split below"); pause(1.5); look(); try tap("Pane options"); try tap("Close pane") }
        step("close a tab") { try tap("Close tab"); pause(1); look() }
        step("close the others") { if spots().filter({ $0.label == "Close tab" }).count > 1 { let tab = try see("Tab"); try hold(tab.label); try tap("Close the others") }; look() }
        step("open one that was closed lately") { try tap("tabs-open-notes"); look(); clear(); touch(at(0.5, 0.9)) }
    }

    func test5DarkCzechSideways() throws {
        start()
        step("dark") { try settings("LOOK"); try tap("Dark"); look(); try library(); look(); try newNote("In the dark", ["Lined"]); try draw(wave(from: at(0.3, 0.3), to: at(0.6, 0.3))); look()
            // Colours stay as they were drawn, so the first pen, a black one, does not show on dark paper. Any other does.
            guard let red = spots().filter({ $0.label == "Ballpoint pen, red" }).first else { throw Wrong(description: "there is no red pen") }
            touch(red.middle); try changes { try draw(wave(from: at(0.3, 0.5), to: at(0.6, 0.5))) }; look()
        }
        step("paper stays light when it is asked to") { try settings("LOOK"); try tap("Darken paper in dark theme"); try tap("Back"); try tap("tab-library"); try tap("In the dark"); pause(1.5); look(); let paper = lightness(CGRect(x: 100, y: 700, width: 300, height: 200)); try settings("LOOK"); try tap("Darken paper in dark theme"); try tap("Light"); try check(paper > 0.7, "the paper is dark (\(paper))") }
        step("compact") { try settings("LOOK"); try tap("Compact layout"); look(); try tap("Compact layout") }
        step("Czech, chosen in the app") { try settings("LOOK"); try tap("Čeština"); pause(2); look(); _ = try see("Nastavení"); try tap("settings-section-SYNC"); look("Czech sync"); try tap("settings-section-LOOK"); try tap("English"); pause(1.5); _ = try see("Settings") }
        step("on its side") {
            try library()
            XCUIDevice.shared.orientation = .landscapeLeft; pause(3); look("library on its side")
            try check(app.windows.firstMatch.frame.width > app.windows.firstMatch.frame.height, "the app did not turn")
            XCUIDevice.shared.orientation = .portrait; pause(3)
        }
        step("left and come back") { try tap("In the dark"); pause(1); XCUIDevice.shared.press(.home); pause(3); app.activate(); pause(3); _ = try see("Lasso select"); look() }
        step("ended and started again") { app.terminate(); start(); pause(2); look(); try check(isThere("Lasso select") || isThere("In the dark"), "the note is not there any more") }
    }
}
