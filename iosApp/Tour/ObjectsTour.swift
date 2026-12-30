import XCTest

/// Everything the Insert menu puts on a page, and every entry of the menus that belong to it.
final class ObjectsTour: Tour {
    private func menu(_ tag: String) throws { try tap(tag) }

    /// Where the picture itself is while it is cropped: two wide and three high, in the middle of the room there is.
    private func cropped() throws -> CGRect {
        let room = try see("crop-picture").frame
        let width = min(room.width, room.height * 2 / 3)
        return CGRect(x: room.midX - width / 2, y: room.midY - width * 0.75, width: width, height: width * 1.5)
    }

    /// Before its name each marker shows what it looks like.
    private func mark(_ marker: String) throws {
        func entry() -> Spot? { spots().last { $0.label.hasSuffix(marker) } }
        if entry() == nil { if !isThere("List markers") { touch(at(0.8, 0.3)) }; try tap("List markers") }
        guard let one = entry() else { throw Wrong(description: "“\(marker)” is not in the menu") }
        say("PRESSED", "\(one.kind.rawValue) | \(one.id) | \(one.label)", "marker"); touch(one.middle); pause(); look()
    }

    func test1TextAndTables() throws {
        start()
        step("make a note for text") { try newNote("Text", ["Blank"]) }
        step("open the Insert menu") { try tap("editor-insert"); look(); touch(at(0.2, 0.8)) }
        step("a text box") { try insert("Text box"); app.typeText("Words in a box"); look() }
        for button in ["Bold", "Italic", "Underline", "Strikethrough", "Align centre", "Align right", "Justify", "Align left", "Bullet list", "Numbered list", "Checklist"] {
            step("typing: \(button)") { try tap(button); app.typeText(" \(button)"); look() }
        }
        step("list markers") { try tap("Bullet list"); try tap("List markers"); look() }
        for marker in ["Filled circle", "Hollow circle", "Square", "Dash"] {
            step("marker \(marker)") { try mark(marker) }
        }
        step("number markers") { if !isThere("Numbered list") { touch(at(0.8, 0.3)) }; try tap("Numbered list"); try tap("List markers"); look() }
        for marker in ["Letters", "Capital letters", "Roman numerals", "Capital roman numerals", "Circled numbers", "Numbers"] {
            step("marker \(marker)") { try mark(marker) }
        }
        for style in ["Title", "Heading 1", "Heading 2", "Heading 3", "Quote", "Code", "Caption", "Body"] {
            step("style \(style)") { try tap("Paragraph style"); if style == "Title" { look("styles") }; try tap(style); look() }
        }
        step("text colour") { try tap("Text colour"); look(); clear() }
        step("stop typing") { if isThere("Done typing") { try tap("Done typing") }; try see("Lasso select"); look() }
        step("text on the page itself") {
            try tap("Text")
            touch(at(0.4, 0.6))
            app.typeText("Typed on the page")
            look()
            try tap("Done typing")
        }
        step("menu of the text box") { try tap("Text"); touch(at(0.2, 0.1)); look(); _ = try see("object-menu") }
        step("text box: out of the way of what comes next") { let grip = try see("text-object-move"); try changes { try draw([grip.middle, CGPoint(x: grip.frame.midX + 60, y: grip.frame.midY + 700)], seconds: 0.8) }; look() }
        for tag in ["object-menu-lock", "object-menu-lock", "object-menu-edit"] { step("text box: \(tag)") { try menu(tag); look() } }
        step("delete the text box") { clear(); if !isThere("object-menu-delete") { try tap("Text"); touch(CGPoint(x: at(0.3, 0).x, y: at(0, 0.1).y + 700)) }; try changes { try menu("object-menu-delete") }; try changes { try tap("Undo") } }
        step("sticky note") { clear(); try insert("Sticky note"); app.typeText("Remember"); look() }
        step("colour of the sticky note") {
            clear()
            if !isThere("object-menu-colour") { try tap("Text"); touch(at(0.2, 0.16)) }
            try menu("object-menu-colour"); look()
            for index in 0..<6 {
                if !isThere("object-menu-swatch-\(index)") { try menu("object-menu-colour") }
                try tap("object-menu-swatch-\(index)"); look("sticky colour \(index)")
            }
        }
        step("move and resize the sticky note") {
            let grip = try see("text-object-move")
            try changes { try draw([grip.middle, CGPoint(x: grip.frame.midX + 260, y: grip.frame.midY + 330)], seconds: 0.8) }
            let corner = try see("text-object-resize")
            try changes { try draw([corner.middle, CGPoint(x: corner.frame.midX + 90, y: corner.frame.midY + 70)], seconds: 0.8) }
            look()
        }
        step("table window") { clear(); try insert("Table"); _ = try see("table-insert"); look() }
        for button in ["table-rows-more", "table-rows-fewer", "table-columns-more", "table-columns-fewer"] { step("table: \(button)") { try tap(button) } }
        step("put the table in") { try tap("table-insert"); app.typeText("Cell"); look() }
        for entry in ["Insert row below", "Insert column after", "Delete row", "Delete column"] {
            step("table: \(entry)") { try tap("Table"); if entry == "Insert row below" { look("table menu") }; try changes { try tap(entry) }; look() }
        }
        step("table options") { try tap("table-options"); _ = try see("table-options-sheet"); look() }
        tryAll("table options", in: CGRect(x: 0, y: screen.height * 0.3, width: screen.width, height: screen.height * 0.68), except: ["table-export"], pushes: 2)
        step("close the table options") { clear(); closeSheet() }
        step("menu of the table") { clear(); if !isThere("object-menu-export") { try tap("Text"); touch(at(0.5, 0.09)) }; look(); try menu("object-menu-export"); look(); _ = try see("object-menu-export-xlsx") }
        step("export the table as a sheet") { try tap("object-menu-export-xlsx"); pause(2); look(); leaveSystemWindow() }
        step("export the table as a picture") { clear(); if !isThere("object-menu-export") { try tap("Text"); touch(at(0.5, 0.09)) }; if !isThere("object-menu-export-png") { try menu("object-menu-export") }; try tap("object-menu-export-png"); pause(2); look(); leaveSystemWindow() }
    }

    func test2Graphs() throws {
        start()
        step("make a note for graphs") { try newNote("Graphs", ["Blank"]) }
        step("open the graph window") { try insert("Graph"); _ = try see("graph-equation"); look() }
        step("a wrong equation says why") { try type("y = = 2", into: "graph-equation", instead: true); _ = try see("graph-problem"); look() }
        step("a graph with sliders") {
            try type("y = a sin(b x)", into: "graph-equation", instead: true)
            look(); try tap("graph-save"); pause(1.5); look()
        }
        step("move a slider") {
            guard let slider = spots().last(where: { $0.id.hasPrefix("graph-slider") }) else { throw Wrong(description: "there is no slider under the graph") }
            say("PRESSED", "\(slider.kind.rawValue) | \(slider.id) | \(slider.label)", "slider")
            try changes(nil, atLeast: 60) { try draw([slider.middle, CGPoint(x: slider.frame.minX + slider.frame.width * 0.9, y: slider.frame.midY)], seconds: 0.8) }
            look()
            try changes { try tap("Undo") }
        }
        step("menu of the graph") { clear(); if !isThere("object-menu") { try tap("Text"); touch(at(0.5, 0.3)) }; look(); _ = try see("object-menu") }
        step("edit the graph") {
            try tap("object-menu-edit"); _ = try see("graph-equation")
            let from = spots().filter { $0.id.hasPrefix("graph-range") }
            say("COUNT", "ranges", from.map(\.id).joined(separator: ", "))
            for range in from.prefix(2) { try type("-3", into: range.id, instead: true); if range.id.hasSuffix("to") { try type("3", into: range.id, instead: true) } }
            look(); try changes { try tap("graph-save") }; look()
        }
        step("copy the graph") { try tap("object-menu-copy"); look() }
        step("a circle, as a picture") {
            clear(); try insert("Graph"); try type("x^2 + y^2 = 9", into: "graph-equation", instead: true); try tap("graph-as-picture"); pause(1.5); look()
        }
    }

    func test3Pictures() throws {
        start()
        step("make a note for pictures") { try newNote("Pictures", ["Blank"]) }
        step("a picture from Photos") {
            try insert("Picture"); look("where from")
            try tap("Photos"); pause(3); look("Photos")
            // It opens at the favourites, of which there are none.
            press("Photos"); look("all photos")
            // The first press can come before the window of the system listens.
            for _ in 0..<3 where !isThere("object-menu") { touch(CGPoint(x: screen.width * 0.6, y: screen.height * 0.52)); pause(4) }
            look("a photo was pressed")
            _ = try see("object-menu")
            look()
        }
        step("a picture from Files") { clear(); try insert("Picture"); try tap("Files"); try choose("picture.png"); look(); _ = try see("object-menu") }
        step("arrange") { try tap("object-menu-more"); look() }
        step("rotate") { try changes { try tap("object-menu-turn") }; look() }
        step("crop") {
            try tap("object-menu-crop"); _ = try see("crop-picture"); look()
            pause(1)
            let frame = try cropped()
            if try !see("crop-whole").enabled {
                try draw([CGPoint(x: frame.minX + 14, y: frame.minY + 14), CGPoint(x: frame.minX + 140, y: frame.minY + 160)], seconds: 0.8)
            }
            look("cropping")
            try tap("crop-whole"); try tap("crop-cancel")
        }
        step("crop and keep it") {
            if !isThere("object-menu-crop") { try tap("object-menu-more") }
            try tap("object-menu-crop")
            let handle = try cropped()
            for corner in [CGPoint(x: handle.minX + 14, y: handle.minY + 14), CGPoint(x: handle.midX, y: handle.midY)] { try draw([corner, CGPoint(x: corner.x + 90, y: corner.y + 90)], seconds: 0.8) }
            look("cropped"); if try see("crop-done").enabled { try tap("crop-done") }; look()
        }
        step("describe") {
            if !isThere("object-menu-describe") { try tap("object-menu-more") }
            try tap("object-menu-describe"); try type("A circle and a box", into: "describe-field"); look(); try tap("describe-done")
        }
        for tag in ["object-menu-backward", "object-menu-forward", "object-menu-reset-size"] {
            step(tag) { if !isThere(tag) { try tap("object-menu-more") }; try tap(tag); look() }
        }
        step("stretch and resize") {
            for tag in ["text-object-resize", "object-stretch-width", "object-stretch-height"] {
                let grip = try see(tag)
                try changes { try draw([grip.middle, CGPoint(x: grip.frame.midX + 60, y: grip.frame.midY + 60)], seconds: 0.8) }
            }
            look()
        }
        step("lock") { try tap("object-menu-lock"); look(); try check(!(try see("object-menu-delete").enabled), "a locked picture can be deleted"); try tap("object-menu-lock") }
        step("copy and paste the picture") { try tap("object-menu-copy"); pause(1); clear(); try insert("Paste picture"); pause(2); look() }
        step("delete it") { try changes { try tap("object-menu-delete") }; try changes { try tap("Undo") } }
        step("group a picture with a line") {
            clear()
            touch(try see("Ballpoint pen").middle)
            try draw(wave(from: at(0.2, 0.75), to: at(0.5, 0.75)))
            try tap("Lasso select"); if isThere("Just touch") { try tap("Just touch"); closeSheet() }
            let a = at(0.03, 0.03), b = at(0.97, 0.85)
            try draw(loop(CGRect(x: a.x + 40, y: a.y + 40, width: b.x - a.x - 80, height: b.y - a.y - 80)), seconds: 1.6)
            look(); try tap("group"); look(); try tap("ungroup"); look()
        }
        step("ink behind the picture") {
            if !isThere("More for the selection") { throw Wrong(description: "nothing is selected any more") }
            try tap("More for the selection"); try tap("Send to back"); look()
        }
    }

    func test4Files() throws {
        start()
        step("make a note for files") { try newNote("Files", ["Blank"]) }
        step("a PDF") { try insert("PDF"); try choose("two-pages.pdf"); pause(3); look() }
        step("an Excel sheet") { clear(); try insert("Excel sheet"); try choose("harvest.xlsx"); pause(3); look() }
        step("PowerPoint slides as pages") {
            clear(); try insert("PowerPoint slides"); try choose("garden.pptx"); pause(2); look()
            try tap("As pages"); pause(5); look()
        }
        step("PowerPoint slides as pictures") {
            clear(); try insert("PowerPoint slides"); try choose("garden.pptx"); pause(2)
            _ = try see("As pictures", within: 30); try tap("As pictures"); pause(5); look()
        }
        step("all of it in the page sidebar") { clear(); if isThere("Show pages") { try tap("Show pages") }; pause(2); look() }
        step("a scan from a photo") {
            clear(); try insert("Scan from a photo"); pause(1); look()
            if isThere("Files") { try tap("Files") }
            try choose("page-photo.jpg"); _ = try see("scan-crop", within: 15); look()
            try tap("scan-full-photo"); look(); try tap("scan-next"); _ = try see("scan-result", within: 15)
        }
        for filter in ["Document", "Black and white", "Original"] { step("scan as \(filter)") { try tap(filter); pause(2); look() } }
        step("back and put the scan in") { try tap("scan-back"); look(); try tap("scan-next"); _ = try see("scan-insert", within: 15); try tap("scan-insert"); pause(3); look() }
        step("page from template") { clear(); try insert("Page from template"); _ = try see("template-list"); look() }
        step("save this page as a template") {
            try tap("template-save"); try type("My page", into: "template-name"); try tap("template-confirm-save"); pause(1.5); look()
        }
        step("a template of one's own is there, and can be deleted") {
            clear()
            if !isThere("template-list") { try insert("Page from template") }
            _ = try reach("My page", scrolling: middleOfScreen); look()
            try tap("Delete My page"); try gone("Delete My page")
        }
        step("a template on this page") { try tap("template-here"); look(); try tap("Grid", scrolling: middleOfScreen); pause(1.5); look() }
        for template in ["Lined", "Dot grid", "Cornell notes", "Weekly planner", "Checklist", "Meeting notes"] {
            step("template \(template)") {
                clear()
                try insert("Page from template")
                try tap(template, scrolling: middleOfScreen); pause(1.5); look()
            }
        }
    }
}
