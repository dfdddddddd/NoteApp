import XCTest

/// What the other tours went past: zooming, the smaller fields of windows, folders in the list, the password's other ways.
final class RestTour: Tour {
    private func settings(_ section: String) throws {
        if !isThere("settings-section-LOOK") { try library(); try tap("Settings") }
        try tap("settings-section-\(section)"); pause(0.6)
    }
    private var page: CGRect { CGRect(x: 290, y: 90, width: screen.width - 300, height: screen.height - 130) }

    func test1Note() throws {
        start()
        step("a note to zoom in") { try newNote("Rest", ["Grid"]); try draw(wave(from: at(0.3, 0.3), to: at(0.7, 0.3))) }
        for button in ["Zoom in", "Zoom in", "Zoom out", "Fit"] { step("zoom: \(button)") { try changes(nil, atLeast: 200) { try tap(button) }; look() } }
        step("zoom: a percentage of the list") {
            guard let shown = spots().first(where: { $0.label.hasSuffix("%") }) else { throw Wrong(description: "the zoom is not shown") }
            say("PRESSED", "\(shown.kind.rawValue) | \(shown.id) | \(shown.label)", "zoom"); touch(shown.middle); pause(1); look(); clear(); try tap("Fit"); pause(1)
        }
        step("write after zooming") { try changes { try draw(wave(from: at(0.3, 0.6), to: at(0.6, 0.6))) }; look() }
        step("a colour by its parts") {
            try tap("Colour")
            for (part, value) in [("colour-channel-R", "200"), ("colour-channel-G", "30"), ("colour-channel-B", "120")] {
                try type(value, into: part, instead: true)
                // The digits come in a small window of their own, and the first press beside it only closes that.
                if isThere("dismiss popup") || isThere("PopoverDismissRegion") { touch(CGPoint(x: screen.width * 0.6, y: screen.height * 0.16)); pause(0.6) }
            }
            look(); try check(try see("Hex").value.uppercased().contains("C81E78"), "the colour is \(find("Hex")?.value ?? "not shown")"); closeSheet()
        }
        step("copy with the lasso, and paste by the button") {
            try tap("Lasso select"); if isThere("Just touch") { closeSheet() }
            try draw(loop(CGRect(x: at(0.25, 0).x, y: at(0, 0.52).y, width: paper.width * 0.45, height: 190)), seconds: 1.4)
            try tap("Copy selection"); if isThere("Clear selection") { try tap("Clear selection") }
            look(); try changes { try tap("paste-ink"); pause(1) }; look(); clear()
        }
        step("a sheet by its handle, and by its cross") {
            try tap("Colour"); let handle = try see("Drag handle"); try draw([handle.middle, CGPoint(x: handle.frame.midX, y: screen.height - 30)], seconds: 0.3); pause(1)
            try check(!isThere("Hex"), "the sheet is still there"); look()
        }
        step("pages: add two and go by the list") {
            try noteMenu("Add page"); try noteMenu("Add page"); if isThere("Show pages") { try tap("Show pages") }
            try tap("Page 1"); pause(1); look(); try seePart("Page 1 of 3"); try tap("Page 3"); pause(1); look(); try seePart("Page 3 of 3")
        }
        step("anchor a graph to text") {
            try newNote("Anchored", ["Blank"]); try tap("Text"); touch(at(0.4, 0.5)); app.typeText("Words to hold on to"); try tap("Done typing")
            try insert("Graph"); try type("y = x", into: "graph-equation", instead: true)
            for (field, value) in [("graph-range-axis-up-from", "-4"), ("graph-range-axis-up-to", "6")] { try type(value, into: field, instead: true) }
            look(); try tap("graph-save"); pause(1.5); try tap("object-menu-text-anchor"); look(); try check(try see("object-menu-text-anchor").on, "it is not anchored")
        }
        for template in ["template-row-builtin:graph", "template-row-builtin:music"] {
            step("template \(template)") {
                try newNote("Plain \(template.suffix(5))", ["Blank"]); try insert("Page from template"); pause(1)
                look("templates"); try tap(template, scrolling: middleOfScreen); pause(0.6); if isThere("template-new-page") { try tap("template-new-page"); pause(1); try seePart("of 2") }; look()
            }
        }
    }

    func test2Library() throws {
        start()
        step("two notes and a folder") {
            for name in ["Leaf", "Stone"] { try newNote(name, ["Blank"]) }
            try library(); try tap("library-new-folder"); try type("Garden", into: "Name"); try tap("Create"); try hold("Garden"); try tap("New folder inside"); try type("Pond", into: "Name"); try tap("Create"); pause(1)
        }
        step("fold the folders up and open them") { if isThere("Hide folders in Garden") { try tap("Hide folders in Garden"); try gone("Pond") }; look(); try tap("Show folders in Garden"); _ = try see("Pond") }
        step("into a folder by its tile, and its menu") {
            try tap("Folder view"); pause(0.6); look()
            guard let tile = spots().first(where: { $0.id.hasPrefix("library-folder-tile") }) else { throw Wrong(description: "there are no tiles") }
            say("PRESSED", "\(tile.kind.rawValue) | \(tile.id) | \(tile.label)", "tile"); touch(tile.middle); pause(1); look()
            if isThere("Folder menu") { try tap("Folder menu"); look(); clear(); touch(at(0.5, 0.9)) }
            try tap("library-scope-all"); try tap("List view")
        }
        step("choose, make favourites, move to a new folder") {
            try tap("library-menu"); try tap("library-select"); try tap("library-select-all")
            try tap("Favourite"); pause(1); look()
            if !isThere("library-move-selected") { try tap("library-menu"); try tap("library-select"); try tap("library-select-all") }
            try tap("library-move-selected"); try tap("New folder…"); look(); try type("Made on the way", into: "Name"); try tap("Create"); pause(1); look(); try library(); _ = try see("Made on the way")
        }
        step("group the favourites") {
            guard let pill = ["By date", "By folder", "Not grouped"].compactMap({ find($0) }).first else { throw Wrong(description: "there is no button for grouping") }
            touch(pill.middle); look(); clear(); touch(CGPoint(x: screen.width * 0.6, y: screen.height * 0.8))
        }
        step("delete the chosen ones") { try library(); try tap("library-menu"); try tap("library-select"); try tap("library-select-all"); try tap("library-delete-selected"); pause(1); look(); if isThere("Undo") { try tap("Undo") }; _ = try see("Leaf") }
        step("join from the library") { if isThere("Stop choosing notes") { try tap("Stop choosing notes") }; try tap("library-menu"); try tap("library-join"); look(); clear() }
    }

    /// Once in many times nothing followed the choice of a file. Is it lost, or only late?
    func test5SameFileManyTimes() throws {
        start()
        step("make a note for many files") { try newNote("Many", ["Blank"]) }
        for time in 1...8 {
            step("a file chosen, time \(time)") {
                clear(); try insert("PowerPoint slides"); try choose("garden.pptx")
                let since = Date(); _ = try see("As pictures", within: 40)
                say("COUNT", "seconds until it is asked", String(format: "%.1f", Date().timeIntervalSince(since)))
                try tap("Cancel")
            }
        }
    }

    func test3Password() throws {
        start()
        var words: [String] = []
        step("lock a note") {
            try newNote("Secret", ["Blank"]); try draw(wave(from: at(0.3, 0.3), to: at(0.7, 0.3))); try noteMenu("Lock with a password")
            try tap("Show the password"); try type("first words", into: "lock-password"); try type("first words", into: "lock-password-again"); look("the password shown"); try tap("lock-confirm")
            _ = try see("lock-word-0", within: 20)
            words = (0..<12).compactMap { find("lock-word-\($0)")?.label }
            try tap("Copy"); try tap("I have it"); try answer(words)
        }
        step("change the password") {
            try settings("LOCK"); try tap("lock-change-password"); pause(0.6); look()
            try passwords(old: "first words", new: "second words"); pause(3); look(); clear()
        }
        step("a new recovery code") {
            try settings("LOCK"); try tap("lock-new-code"); pause(0.6); look()
            if isThere("lock-password") { try type("second words", into: "lock-password"); try tap("lock-confirm") }
            _ = try see("lock-word-0", within: 20); look()
            words = (0..<12).compactMap { find("lock-word-\($0)")?.label }
            try tap("I have it"); try answer(words)
        }
        step("forgotten: open it with the recovery code") {
            try settings("LOCK"); if isThere("lock-now") { try tap("lock-now") }
            try tap("Back"); try tap("Secret"); if !isThere("lock-password") { try tap("lock-unlock") }
            try tap("lock-forgotten"); pause(0.6); look()
            try type(words.joined(separator: " "), into: "lock-code"); look(); try tap("lock-confirm"); pause(4); look()
            if isThere("lock-password-again") { try type("third words", into: "lock-password"); try type("third words", into: "lock-password-again"); try tap("lock-confirm"); pause(3) }
            look(); _ = try see("Lasso select", within: 20)
        }
    }

    private func answer(_ words: [String]) throws {
        for index in 0..<2 {
            let field = try see("lock-check-\(index)")
            guard let number = Int((field.label + field.value).filter(\.isNumber)), words.indices.contains(number - 1) else { throw Wrong(description: "which word is asked for cannot be read: \(field.label)") }
            try type(words[number - 1], into: "lock-check-\(index)")
        }
        try tap("lock-confirm"); pause(3)
    }

    /// The old one is asked for first, in a window of its own or not at all when the notes are open.
    private func passwords(old: String, new: String) throws {
        if !isThere("lock-password-again") { try type(old, into: "lock-password"); try tap("lock-confirm"); _ = try see("lock-password-again", within: 20) }
        try type(new, into: "lock-password"); try type(new, into: "lock-password-again"); try tap("lock-confirm")
    }

    func test4Settings() throws {
        start()
        step("found by searching, and gone to") { try library(); try tap("Settings"); try type("paper", into: "settings-search"); pause(1); look(); guard let hit = spots().first(where: { $0.label.hasPrefix("Paper colour") }) else { throw Wrong(description: "it finds nothing") }; say("PRESSED", "\(hit.kind.rawValue) | \(hit.id) | \(hit.label)", "hit"); touch(hit.middle); pause(1); look(); app.typeText("\n") }
        for kind in ["assistant-kind-CLAUDE", "assistant-kind-OWN_COMPUTER", "assistant-kind-OFF"] { step(kind) { try settings("ASSISTANT"); try tap(kind, scrolling: page); pause(0.6); look() } }
        step("every service that can be added") {
            try settings("ASSISTANT"); try tap("assistant-add", scrolling: page); pause(0.6)
            let known = spots().filter { $0.id.hasPrefix("assistant-known-") }.map(\.id)
            for (index, one) in known.enumerated() {
                if index > 0 { try tap("assistant-add", scrolling: page); pause(0.6) }
                try tap(one, scrolling: page); pause(0.8); look("service \(one)")
                if isThere("assistant-key") { try type("not-a-key", into: "assistant-key"); app.typeText("\n"); pause(0.5) }
                try tap("assistant-remove", scrolling: page); try tap("assistant-remove-yes"); pause(0.5)
            }
        }
        step("connect to a computer that is not there") {
            try settings("ASSISTANT"); try tap("assistant-kind-OWN_COMPUTER", scrolling: page); try type("127.0.0.1", into: "assistant-address"); try tap("assistant-find-models", scrolling: page); pause(8); look()
            try tap("assistant-kind-OFF", scrolling: page)
        }
        // An iPad cannot be the place others come to, so it only enters the code of another device.
        step("the code of another device") { try settings("SYNC"); try tap("device-join", scrolling: page); pause(1); look(); clear() }
        step("where a NAS keeps the notes") { try settings("SYNC"); try tap("Use your own NAS", scrolling: page); try type("home/Other", into: "nas-folder", instead: true); try tap("Show the password"); look(); try tap("Cancel") }
        step("close the other tabs") {
            for name in ["One", "Two"] { try newNote(name, ["Blank"]) }
            try hold("Two"); look(); try tap("Close the others"); pause(1); look(); try check(find("One") == nil, "the other one is still open")
        }
    }
}
