import XCTest

/// The menu of a note: its pages, searching, exporting, recording, versions, the lock and maths.
final class PagesTour: Tour {
    func test1Pages() throws {
        start()
        step("make a note with pages") { try newNote("Pages", ["Lined"]); try draw(wave(from: at(0.3, 0.3), to: at(0.7, 0.3))) }
        step("the menu of the note") { try tap("Note menu"); look(); touch(at(0.2, 0.8)) }
        step("add a page") { try noteMenu("Add page"); try seePart("of 2"); look() }
        step("duplicate a page") { try noteMenu("Duplicate page"); pause(1); try seePart("of 3"); look() }
        step("page sidebar") { if isThere("Show pages") { try tap("Show pages") }; pause(1); look(); try tap("Hide pages"); try tap("Show pages") }
        step("show this page in the library") { try noteMenu("Show this page in the library"); look() }
        step("rename") { try noteMenu("Rename"); try type("Pages renamed", into: "Name", instead: true); look(); try tap(isThere("Rename") ? "Rename" : "Save"); _ = try see("Pages renamed") }
        step("the library knows the new name and the pages") { try library(); try seePart("Pages renamed,"); try seePart("3 pages"); look(); try tap("tab-library"); touch(try see("Pages renamed").middle); pause(1.5); _ = try see("Note menu") }
        step("page setup") { try noteMenu("Page setup"); _ = try see("Ruling"); look() }
        tryAll("page setup", in: CGRect(x: 0, y: screen.height * 0.2, width: screen.width, height: screen.height * 0.78), except: ["Use for the whole note"], pushes: 4)
        step("use the setup for the whole note") { try tap("Use for the whole note", scrolling: middleOfScreen); pause(1); look(); closeSheet() }
        for (canvas, sub) in [("Endless scroll", ["Across", "Down", "A5", "LETTER", "A4"]), ("Infinite canvas", []), ("Pages", ["Scroll across", "One page", "Scroll down"])] {
            step("canvas \(canvas)") {
                try noteMenu("Canvas and navigation"); try tap(canvas); pause(0.8); look("canvas sheet \(canvas)")
                for choice in sub { try tap(choice); try check(try see(choice).on, "\(choice) is not chosen") }
                closeSheet(); pause(1); look()
            }
        }
        step("clear the page") { try changes { try noteMenu("Clear page"); pause(1); look(); if isThere("Clear everything") { try tap("Clear everything") } } ; try tap("Undo") }
        step("delete a page") { try noteMenu("Delete page"); pause(1); look(); _ = try see("Page"); try tap("Undo") }
        step("show on watch") { try noteMenu("Show on watch"); try noteMenu("Show on watch") }
        step("pull past the end for a new page") {
            for _ in 0..<4 { try drawAll([[at(0.45, 0.8), at(0.45, 0.2)], [at(0.55, 0.8), at(0.55, 0.2)]], seconds: 0.4) }
            look()
        }
    }

    func test2Find() throws {
        start()
        step("make a note to search in") { try newNote("Search", ["Blank"]); try tap("Text"); touch(at(0.3, 0.2)); app.typeText("the cat and the Cat and the dog"); try tap("Done typing") }
        step("search") { try tap("Search in this note"); try type("cat", into: "find-field"); pause(1); look(); _ = try see("1 of 2") }
        step("next and previous") { try tap("Next match"); _ = try see("2 of 2"); try tap("Previous match"); _ = try see("1 of 2") }
        step("capitals count") { try tap("Replace"); try tap("Match accents and capitals"); pause(1); look(); _ = try see("1 of 1"); try tap("Match accents and capitals") }
        step("replace one") { try type("bird", into: "replace-field"); try changes { try tap("replace-one") }; look() }
        step("replace all") { try tap("replace-all"); pause(1); look(); _ = try see("Nothing found") }
        step("close the search and undo") { try tap("Close search"); try changes { try tap("Undo") }; look() }
    }

    func test3Export() throws {
        start()
        step("make a note to export") { try newNote("Export me", ["Grid"]); try draw(wave(from: at(0.3, 0.3), to: at(0.7, 0.3))); try noteMenu("Add page") }
        step("the export window") { try noteMenu("Export and share"); look(); try tap("PDF, picture"); _ = try see("export-share"); look() }
        for format in ["export-format-PNG", "export-format-JPEG", "export-format-DOCX", "export-format-TXT", "export-format-PDF"] {
            step("format \(format)") { try tap(format); look() }
        }
        step("pages: this one, chosen, a wrong range") {
            for choice in spots().filter({ $0.id.hasPrefix("export-pages-") }) { try tap(choice.id) }
            if !isThere("export-range") { try tap("Choose…") }
            try type("9", into: "export-range", instead: true); pause(0.8); look(); _ = try see("export-range-error")
            try type("1-2", into: "export-range", instead: true); try gone("export-range-error")
        }
        for format in ["export-format-PDF", "export-format-PNG", "export-format-JPEG", "export-format-DOCX", "export-format-TXT"] {
            step("share as \(format)") {
                if !isThere("export-share") { clear(); try noteMenu("Export and share"); try tap("PDF, picture") }
                try tap(format)
                if format.hasSuffix("PNG") {
                    for dpi in spots().filter({ $0.id.hasPrefix("export-dpi") }) { try tap(dpi.id) }
                    try tap("export-transparent"); try tap("export-transparent"); try tap("export-dpi-150")
                }
                try tap("export-share"); pause(5); look()
                leaveSystemWindow()
            }
        }
        step("save to a folder") {
            clear(); try noteMenu("Export and share"); try tap("PDF, picture"); try tap("export-format-PDF"); try tap("export-folder")
            try openAppFolder(); press("Open", right: true); pause(4); look()
        }
        step("share the note itself") { clear(); try noteMenu("Export and share"); try tap("Share…"); pause(4); look(); leaveSystemWindow() }
        step("save a copy of the note") { clear(); try noteMenu("Export and share"); try tap("Save a copy"); pause(2); look(); leaveSystemWindow() }
    }

    func test4Recording() throws {
        start()
        step("record") {
            try newNote("Sound", ["Blank"]); try noteMenu("Record audio"); pause(2); look()
            if let allow = find("Allow") ?? find("OK") { touch(allow.middle) } else {
                let board = XCUIApplication(bundleIdentifier: "com.apple.springboard")
                for name in ["Allow", "OK"] where board.buttons[name].exists { board.buttons[name].tap() }
            }
            pause(2); _ = try see("audio-stop"); try draw(wave(from: at(0.3, 0.4), to: at(0.7, 0.4))); pause(2); look()
        }
        step("stop") { try tap("audio-stop"); _ = try see("audio-play"); look() }
        for tag in ["audio-play", "audio-play", "audio-replay", "audio-tap-to-jump"] { step(tag) { try tap(tag); pause(1); look() } }
        step("tap writing to listen") { touch(at(0.32, 0.4)); pause(1); look() }
        step("place in the recording") { let bar = try see("audio-seek"); touch(CGPoint(x: bar.frame.minX + bar.frame.width * 0.7, y: bar.frame.midY)); look() }
        step("fold and open the player") { try tap("audio-collapse"); look(); try tap("audio-pill"); _ = try see("audio-play") }
        step("take it off the page") { try tap("audio-remove-from-note"); _ = try see("audio-add-to-note"); look() }
        for index in -1..<4 { step("colour \(index) of the recording") { try tap("audio-color-\(index)") } }
        step("put it on the page again") { try tap("audio-add-to-note"); pause(1); look(); _ = try see("audio-remove-from-note") }
        step("take it off the page and delete it") { try tap("audio-remove-from-note"); try tap("audio-delete"); pause(1); look(); try tap("Undo"); look() }
    }

    /// A version is kept whenever the app is left.
    private func goAway() { XCUIDevice.shared.press(.home); pause(4); app.activate(); pause(3) }

    func test5VersionsLockMaths() throws {
        start()
        step("a note with versions") { try newNote("Versions", ["Blank"]); try draw(wave(from: at(0.3, 0.3), to: at(0.7, 0.3))); goAway(); try draw(wave(from: at(0.3, 0.4), to: at(0.7, 0.4))); goAway() }
        step("version history") { try noteMenu("Version history"); pause(1.5); look() }
        step("look at a version") {
            guard let version = spots().last(where: { $0.id.hasPrefix("history-version") }) else { throw Wrong(description: "there are no versions") }
            say("PRESSED", "\(version.kind.rawValue) | history-version | \(version.label)", "version"); touch(version.middle); pause(1); look()
        }
        step("name a version") { try tap("history-menu"); look(); try tap("Name this version"); try type("First", into: "Name"); look(); try tap("Save"); _ = try see("First") }
        step("take the name off") { try tap("history-menu"); try tap("Take the name off") }
        step("save it as a new note") { try tap("history-menu"); try tap("Save as a new note"); pause(1); look() }
        step("restore it") { try tap("history-restore"); pause(1.5); look() }
        step("leave the history") { if isThere("history-list") { try tap("Back") }; _ = try see("Note menu") }

        step("lock with a password: the first time") {
            try noteMenu("Lock with a password"); _ = try see("lock-password"); look()
            try type("correct horse", into: "lock-password"); try type("correct horse", into: "lock-password-again"); look(); try tap("lock-confirm")
            _ = try see("lock-word-0", within: 20)
        }
        var words: [String] = []
        step("the words of the recovery code") {
            words = (0..<12).compactMap { find("lock-word-\($0)")?.label }
            try check(words.count == 12, "\(words.count) words are shown")
            for button in ["Copy", "I have it"] { try tap(button) }
        }
        step("check the words") {
            for index in 0..<2 {
                let field = try see("lock-check-\(index)")
                guard let number = Int((field.label + field.value).filter(\.isNumber)), words.indices.contains(number - 1) else { throw Wrong(description: "which word is asked for cannot be read: \(field.label) \(field.value)") }
                try type(words[number - 1], into: "lock-check-\(index)")
            }
            try tap("lock-confirm"); pause(3); look()
        }
        step("lock now, and open with a wrong and the right password") {
            try library(); try tap("Settings"); try tap("settings-section-LOCK"); try tap("lock-now"); look(); try tap("Back")
            try tap("Versions"); if !isThere("lock-password") { try tap("Unlock") }; _ = try see("lock-password"); try type("wrong", into: "lock-password"); try tap("lock-confirm"); _ = try see("This password does not open the note.", within: 20); look()
            try type("correct horse", into: "lock-password", instead: true); try tap("lock-confirm"); _ = try see("Lasso select", within: 20); look()
        }
        step("remove the lock") { try noteMenu("Remove the lock"); pause(3); look(); _ = try see("Note menu") }

        step("maths: write 1 + 1 =") {
            try newNote("Maths", ["Blank"])
            let x = at(0.25, 0).x, y = at(0, 0.3).y
            try draw([CGPoint(x: x, y: y), CGPoint(x: x + 2, y: y + 70)])
            try draw([CGPoint(x: x + 50, y: y + 36), CGPoint(x: x + 100, y: y + 36)]); try draw([CGPoint(x: x + 75, y: y + 10), CGPoint(x: x + 75, y: y + 62)])
            try draw([CGPoint(x: x + 150, y: y), CGPoint(x: x + 151, y: y + 70)])
            try draw([CGPoint(x: x + 200, y: y + 26), CGPoint(x: x + 250, y: y + 26)]); try draw([CGPoint(x: x + 200, y: y + 46), CGPoint(x: x + 250, y: y + 46)])
            try tap("Lasso select"); if isThere("Just touch") { closeSheet() }
            try draw(loop(CGRect(x: x - 40, y: y - 40, width: 340, height: 150)), seconds: 1.4)
            try tap("More for the selection"); look(); try tap("read-maths"); _ = try see("maths-sheet", within: 30); pause(3); look()
        }
        step("correct the signs") {
            for sign in ["maths-sign-0", "maths-sign-2"] { try tap(sign); look(); try tap("maths-choice-1", scrolling: middleOfScreen); pause(1) }
            look()
        }
        for tag in ["maths-solve", "maths-hint", "maths-check", "maths-copy", "maths-copy-text", "maths-show-on-page"] { step(tag) { try tap(tag, scrolling: middleOfScreen); pause(1.5); look() } }
    }
}
