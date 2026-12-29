import XCTest

/// The library: making, finding, sorting, putting away and throwing away notes and folders.
final class LibraryTour: Tour {
    private var list: CGRect { CGRect(x: screen.width * 0.35, y: screen.height * 0.2, width: screen.width * 0.55, height: screen.height * 0.6) }

    private func menuOf(_ note: String, _ entry: String) throws {
        let row = try reach(note, scrolling: list)
        let buttons = spots().filter { $0.id.hasPrefix("library-note-menu") && $0.frame.width > 2 }
        guard let dots = buttons.min(by: { hypot($0.frame.midX - row.frame.maxX, $0.frame.midY - row.frame.midY) < hypot($1.frame.midX - row.frame.maxX, $1.frame.midY - row.frame.midY) }) else { throw Wrong(description: "no note has a menu") }
        say("PRESSED", "\(dots.kind.rawValue) | library-note-menu | \(dots.label)", "menu of \(note)")
        touch(dots.middle)
        look("menu of \(note)")
        try tap(entry)
    }

    func test1NewNotes() throws {
        start()
        step("the library is there") { try library(); look() }
        step("the window for a new note") { try tap("New note"); _ = try see("Create"); look() }
        tryAll("new note", in: middleOfScreen.insetBy(dx: -90, dy: 0), except: ["Create", "Cancel", "New note from a PDF"], pushes: 4)
        step("the window with the keyboard open") {
            for _ in 0..<6 where !isThere("Name") { push(middleOfScreen, up: false) }
            try type("A name", into: "Name"); look()
        }
        step("leave it") { try tap("Cancel"); try gone("Create") }
        for (name, choices) in [
            ("Paged A5 landscape", ["A5", "Landscape", "Dotted"]), ("Endless sideways", ["Infinite scroll", "Scroll sideways", "Lined"]),
            ("Canvas grid", ["Infinite canvas", "Grid"]), ("Cornell", ["Cornell"]), ("Isometric", ["Isometric"]), ("Music", ["Music"]), ("Graph paper", ["Graph"]),
        ] {
            step("new note “\(name)”") {
                try newNote(name, choices)
                try changes { try draw(wave(from: at(0.3, 0.4), to: at(0.7, 0.4))) }
                look()
            }
        }
        step("a new note from a PDF") {
            try library(); try tap("library-menu"); look("library menu"); try tap("library-new-from-pdf"); pause(2); look()
            if !isThere("two-pages.pdf") && !isThere("two-pages") { for place in ["Browse", "On My iPad", "NoteApp", "Test files"] { if let spot = find(place) { touch(spot.middle); pause(1.2) } } }
            try tap(isThere("two-pages.pdf") ? "two-pages.pdf" : "two-pages"); pause(1)
            if let open = find("Open") { touch(open.middle) }
            _ = try see("Lasso select", within: 15); pause(2); look()
        }
    }

    func test2Looks() throws {
        start()
        step("go to the library") { try library() }
        for view in ["Grid view", "Folder view", "List view"] { step(view) { try tap(view); try check(try see(view).on, "it is not chosen"); look() } }
        for sort in ["Name", "Date created", "Last opened", "Time spent", "Date modified"] {
            step("sort by \(sort)") {
                guard let pill = ["Date modified", "Name", "Date created", "Last opened", "Time spent"].compactMap({ find($0) }).filter({ $0.frame.minY < 160 }).first else { throw Wrong(description: "there is no button for sorting") }
                touch(pill.middle)
                if sort == "Name" { look("sorting") }
                try tap(sort); look()
            }
        }
        for way in ["Oldest first", "Newest first"] { step(way) { try tap("Date modified"); try tap(way) } }
        for group in ["By folder", "Not grouped", "By date"] {
            step("group \(group)") {
                guard let pill = ["By date", "By folder", "Not grouped"].compactMap({ find($0) }).first else { throw Wrong(description: "there is no button for grouping") }
                touch(pill.middle); if group == "By folder" { look("grouping") }; try tap(group); look()
            }
        }
        step("fold a group up and open it") {
            guard let heading = spots().first(where: { $0.id.hasPrefix("library-group-") }) else { throw Wrong(description: "there are no groups") }
            say("PRESSED", "\(heading.kind.rawValue) | library-group | \(heading.label)", "group")
            try changes(list.integral) { touch(heading.middle) }; look(); touch(heading.middle)
        }
        for size in ["Off", "Large", "Small"] { step("previews \(size)") { try tap("library-menu"); try tap(size); look() } }
        step("search") {
            try tap("library-search-open"); app.typeText("canvas"); pause(1.5); look()
            _ = try see("Canvas grid"); try tap("Clear"); app.typeText("zzzz"); pause(1); look(); _ = try see("library-search-empty")
            try tap("Close search")
        }
        for scope in ["library-scope-favourites", "library-scope-recent", "library-scope-trash", "library-scope-all"] { step(scope) { try tap(scope); look() } }
    }

    func test3Notes() throws {
        start()
        step("a note to work with") { try newNote("Work note", ["Blank"]); try draw(wave(from: at(0.3, 0.4), to: at(0.7, 0.4))); try library() }
        step("favourite") { try menuOf("Work note", "Add to favourites"); try tap("library-scope-favourites"); _ = try see("Work note"); look(); try tap("library-scope-all") }
        step("not a favourite any more") { try menuOf("Work note", "Remove from favourites") }
        step("rename") { try menuOf("Work note", "Rename"); try type("Renamed", into: "Name", instead: true); look(); try tap(isThere("Rename") ? "Rename" : "Save"); _ = try see("Renamed") }
        step("show on watch") { try menuOf("Renamed", "Show on watch"); try menuOf("Renamed", "Show on watch") }
        step("version history") { try menuOf("Renamed", "Version history"); pause(1); look(); try tap("Back") }
        step("open beside this one") { try menuOf("Renamed", "Open beside this one"); pause(1.5); look(); if isThere("Pane options") { try tap("Pane options"); if isThere("Close pane") { try tap("Close pane") } }; try library() }
        step("save a copy") {
            try menuOf("Renamed", "Save a copy"); pause(2); look()
            for place in ["Browse", "On My iPad", "NoteApp"] { if let spot = find(place) { touch(spot.middle); pause(1.2) } }
            look("where to save"); try tap("Open"); pause(2); look(); try library()
        }
        step("import that copy") {
            try tap("library-menu"); try tap("library-import"); pause(2)
            for place in ["Browse", "On My iPad", "NoteApp"] { if let spot = find(place) { touch(spot.middle); pause(1.2) } }
            look(); try tap(isThere("Renamed.inknote") ? "Renamed.inknote" : "Renamed"); pause(1)
            if let open = find("Open") { touch(open.middle) }
            pause(3); look()
        }
        step("swipe to the right: favourite") {
            try library(); try tap("List view")
            let row = try reach("Renamed", scrolling: list)
            try draw([CGPoint(x: row.frame.minX + 40, y: row.frame.midY), CGPoint(x: row.frame.minX + 520, y: row.frame.midY)], seconds: 0.4)
            pause(1); look()
        }
        step("swipe to the left: trash, and undo") {
            let row = try reach("Renamed", scrolling: list)
            try draw([CGPoint(x: screen.width - 160, y: row.frame.midY), CGPoint(x: 330, y: row.frame.midY)], seconds: 0.4)
            look(); try tap("Undo", within: 4); _ = try see("Renamed")
        }
        step("move to trash") { try menuOf("Renamed", "Move to trash"); try tap("library-scope-trash"); _ = try see("Renamed"); look() }
        step("restore") { try menuOf("Renamed", "Restore"); try tap("library-scope-all"); _ = try see("Renamed") }
        step("delete permanently") { try menuOf("Renamed", "Move to trash"); try tap("library-scope-trash"); try menuOf("Renamed", "Delete permanently"); look(); try tap("Delete permanently"); pause(1); look() }
        step("empty the trash") {
            try tap("library-scope-all"); try menuOf("Music", "Move to trash"); try tap("library-scope-trash")
            try tap("Empty trash"); look(); let yes = spots().last { $0.label == "Empty trash" && $0.kind == .button }; if let yes { touch(yes.middle) }
            pause(1); _ = try see("Trash is empty"); try tap("library-scope-all")
        }
    }

    func test4FoldersAndMany() throws {
        start()
        step("go to the library") { try library() }
        step("new folder") { try tap("library-new-folder"); app.typeText("School"); look(); try tap("Create"); _ = try see("School") }
        step("menu of a folder") { try hold("School"); look(); try tap("Colour and icon"); _ = try see("Done"); look() }
        for icon in ["school", "book", "science", "calculate", "translate", "code", "draw", "music", "sport", "work", "money", "shopping", "home", "food", "travel", "pets", "favourite", "folder"] {
            step("folder icon \(icon)") { try tap("\(icon) icon", scrolling: middleOfScreen) }
        }
        step("folder colours") { for name in ["Blue", "Teal", "Green", "Yellow", "Orange", "Red", "Purple", "Grey", "No colour", "Red"] { try tap(name, scrolling: middleOfScreen) }; look() }
        step("a folder colour of one's own") { try tap("folder-colour-own", scrolling: middleOfScreen); look() }
        step("keep the look") { try tap("Done"); look() }
        step("rename a folder") { try hold("School"); try tap("Rename"); try type("Studies", into: "Name", instead: true); try tap(isThere("Rename") ? "Rename" : "Save"); _ = try see("Studies") }
        step("folder in a folder") { try hold("Studies"); try tap("New folder inside"); app.typeText("Maths"); try tap("Create"); pause(1); look() }
        step("open a folder and make a note there") { try tap("Studies"); look() }
        step("choose several notes") { try tap("library-scope-all"); try tap("List view"); try tap("library-menu"); try tap("library-select"); look(); try tap("library-select-all"); look(); try tap("library-select-all") }
        step("choose two and move them") {
            let rows = spots().filter { $0.id.hasPrefix("library-note-") && !$0.id.hasPrefix("library-note-menu") }.prefix(2)
            for row in rows { touch(row.middle) }
            look(); try tap("library-move-selected"); look(); try tap("Studies"); pause(1); look()
        }
        step("export several") {
            try tap("library-menu"); try tap("library-select"); try tap("library-select-all"); try tap("library-export-selected"); look(); clear()
        }
        step("stop choosing") { if isThere("Stop choosing notes") { try tap("Stop choosing notes") }; _ = try see("library-menu") }
        step("move a folder") { try tap("Show folders in Studies"); try hold("Maths"); try tap("Move to folder"); look(); try tap("Library (no folder)"); pause(1); look() }
        step("throw a folder away and bring it back") {
            try hold("Maths"); try tap("Move to trash"); try tap("library-scope-trash"); look(); _ = try see("Maths")
            if let menu = spots().last(where: { $0.label == "Folder menu" || $0.label == "Restore" }) { touch(menu.middle); look() }
            if isThere("Restore") { try tap("Restore") }
            try tap("library-scope-all"); _ = try see("Maths")
        }
        step("drag a note onto a folder") {
            guard let row = spots().first(where: { $0.id.hasPrefix("library-note-") && !$0.id.hasPrefix("library-note-menu") }) else { throw Wrong(description: "no notes") }
            let folder = try see("Maths")
            let from = CGPoint(x: row.frame.minX + 120, y: row.frame.midY)
            try draw([from, from, from, from, from, from, folder.middle, folder.middle], seconds: 2.4, hold: 0.4); pause(1); look()
        }
        step("folder tiles, and the Create tile") {
            try tap("Folder view"); look(); try tap("library-create"); look(); touch(CGPoint(x: screen.width * 0.6, y: screen.height * 0.8)); try tap("List view")
        }
    }
}
