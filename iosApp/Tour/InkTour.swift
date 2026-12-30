import XCTest

/// Every pen and everything a pen, the eraser, the lasso, the tape, the ruler and the shapes can be set to.
final class InkTour: Tour {
    private var row = 0

    /// A free place for the next line, so that lines do not lie on each other.
    private func nextLine() -> (CGPoint, CGPoint) {
        let y = 0.16 + 0.05 * Double(row % 12)
        row += 1
        return (at(0.25, y), at(0.75, y))
    }

    private func writes(_ name: String) throws {
        let (from, to) = nextLine()
        try changes(CGRect(x: from.x - 10, y: from.y - 26, width: to.x - from.x + 20, height: 52).integral) { try draw(wave(from: from, to: to)) }
        look(name)
    }

    private func openPen() throws {
        let pens = spots().filter { $0.label.contains(" pen, ") && $0.frame.width > 2 }
        guard let pen = pens.first(where: \.on) ?? pens.first else { throw Wrong(description: "there are no pens on the bar") }
        say("PRESSED", "\(pen.kind.rawValue) | \(pen.id) | \(pen.label)", "pen")
        touch(pen.middle)
        if !isThere("Smoothing") { touch(pen.middle) }
        _ = try see("Smoothing")
    }

    func test1Pens() throws {
        start()
        step("make a paged note") { try newNote("Pens", ["Blank"]) }
        let pens = spots().filter { $0.label.contains(" pen, ") }
        say("COUNT", "pens on the bar", "\(pens.count)")
        for pen in pens {
            step("favourite “\(pen.label)”") {
                touch(try see(pen.label).middle)
                say("PRESSED", "\(pen.kind.rawValue) | \(pen.id) | \(pen.label)", step1)
                // The pen that is already in use opens its settings.
                if isThere("Smoothing") { closeSheet() }
                try writes("favourite \(pen.label)")
            }
        }
        for kind in ["Ballpoint", "Fountain", "Calligraphy", "Pencil", "Brush", "Marker", "Highlighter"] {
            step("pen \(kind)") {
                try openPen()
                try tap(kind)
                try check(try see(kind).on, "\(kind) was pressed and is not chosen")
                look("sheet \(kind)")
                closeSheet()
                try writes("line of \(kind)")
            }
        }
        step("back to the ballpoint") { try openPen(); try tap("Ballpoint"); closeSheet() }
        for slider in ["Size", "Opacity", "Pressure", "Tilt", "Smoothing"] {
            step("pen slider \(slider)") {
                try openPen()
                try slide(slider, to: 0.8)
                look("sheet \(slider)")
                closeSheet()
                try writes("line with \(slider)")
                try openPen()
                try slide(slider, to: slider == "Opacity" ? 0.99 : 0.2)
                closeSheet()
            }
        }
        for style in ["Dashes", "Dots", "Dash and dot", "Solid line"] {
            step("line style \(style)") {
                try openPen()
                try tap(style, scrolling: middleOfScreen)
                if style != "Solid line" {
                    if style != "Dots" { try slide("Length of a dash", to: style == "Dashes" ? 0.5 : 0.3, scrolling: middleOfScreen) }
                    try slide("Space between", to: style == "Dots" ? 0.55 : 0.75, scrolling: middleOfScreen)
                }
                look("sheet \(style)")
                closeSheet()
                try writes("line of \(style)")
            }
        }
        for round in 1...3 { step("undo \(round)") { try changes { try tap("Undo") } } }
        for round in 1...3 { step("redo \(round)") { try changes { try tap("Redo") } } }
        step("two fingers undo") { try changes { try drawAll([[at(0.4, 0.5), at(0.4, 0.5)], [at(0.55, 0.5), at(0.55, 0.5)]], seconds: 0.05) } }
        step("three fingers redo") { try changes { try drawAll([[at(0.35, 0.5), at(0.35, 0.5)], [at(0.5, 0.5), at(0.5, 0.5)], [at(0.65, 0.5), at(0.65, 0.5)]], seconds: 0.05) } }
        step("zoom in with two fingers") { try changes { try drawAll([[at(0.45, 0.45), at(0.25, 0.3)], [at(0.55, 0.55), at(0.75, 0.7)]], seconds: 0.6) }; look() }
        step("move the page with two fingers") { try changes { try drawAll([[at(0.4, 0.6), at(0.4, 0.35)], [at(0.6, 0.6), at(0.6, 0.35)]], seconds: 0.6) }; look() }
        step("zoom out with two fingers") { try changes { try drawAll([[at(0.2, 0.25), at(0.45, 0.45)], [at(0.8, 0.75), at(0.55, 0.55)]], seconds: 0.6) }; look() }
    }
    private var step1: String { "favourite" }

    func test2Colours() throws {
        start()
        step("make a note for colours") { try newNote("Colours", ["Blank"]) }
        step("open the colours") { try tap("Colour"); look() }
        let there = spots().filter { $0.kind == .button || $0.kind == .radioButton }.filter { $0.frame.minY > screen.height * 0.3 && !$0.label.isEmpty }
        say("COUNT", "buttons in the colour sheet", there.map(\.label).joined(separator: ", "))
        for swatch in there where !["More colours", "Swatches"].contains(swatch.label) {
            step("swatch “\(swatch.label)”") {
                try tap(swatch.label)
                try check(try see(swatch.label).on, "it was pressed and is not chosen")
            }
        }
        step("write in the last one") { closeSheet(); try writes("line in the last colour") }
        step("more colours") {
            try tap("Colour")
            try tap("More colours")
            look()
        }
        for strip in ["colour-square", "hue-strip", "colour-opacity-strip"] {
            step("colour part \(strip)") {
                let spot = try see(strip)
                say("PRESSED", "\(spot.kind.rawValue) | \(spot.id) | \(spot.label)", strip)
                try changes(spot.frame.insetBy(dx: -4, dy: -60).integral, atLeast: 10) {
                    try draw([CGPoint(x: spot.frame.minX + spot.frame.width * 0.2, y: spot.frame.midY), CGPoint(x: spot.frame.minX + spot.frame.width * 0.6, y: spot.frame.midY)])
                }
                look()
            }
        }
        step("a colour typed as a number") { try type("2E7D32", into: "Hex", instead: true); look() }
        tryAll("colour sheet", in: CGRect(x: 0, y: screen.height * 0.25, width: screen.width, height: screen.height * 0.75), except: ["colour-", "hue", "Hex"], pushes: 1)
        step("write in one's own colour") { closeSheet(); try writes("line in one's own colour") }
        step("recent colours are kept") { try tap("Colour"); look(); closeSheet() }
    }

    /// An unbroken ballpoint line, whatever was set before.
    private func plainPen(_ kind: String = "Ballpoint") throws {
        try openPen(); try tap(kind); try tap("Solid line", scrolling: middleOfScreen); closeSheet()
    }

    private func fill() throws {
        for y in [0.25, 0.35, 0.45] { try draw(wave(from: at(0.25, y), to: at(0.75, y))) }
    }

    private func eraser(_ choice: String) throws {
        try tap("Eraser")
        if !isThere("Whole stroke") { try tap("Eraser") }
        try tap(choice)
        look("eraser sheet \(choice)")
    }

    func test3Eraser() throws {
        start()
        step("make a note to erase in") { try newNote("Eraser", ["Blank"]); try plainPen(); try fill() }
        let end = { CGRect(x: self.at(0.66, 0).x, y: self.at(0, 0.25).y - 24, width: 80, height: 48).integral }
        step("whole stroke") {
            try eraser("Whole stroke"); closeSheet()
            try changes(end()) { try draw([at(0.4, 0.22), at(0.4, 0.28)]) }
            look()
            try changes(end()) { try tap("Undo") }
        }
        step("only what it passes over") {
            try eraser("Only what it passes over")
            try slide("Size", to: 0.6); closeSheet()
            try stays(end()) { try draw([at(0.4, 0.22), at(0.4, 0.28)]) }
            look()
            let gap = CGRect(x: at(0.4, 0).x - 6, y: at(0, 0.25).y - 24, width: 12, height: 48).integral
            try changes(gap, atLeast: 8) { try tap("Undo") }
        }
        step("circle to erase") {
            try eraser("Circle to erase"); closeSheet()
            try changes { try draw(loop(CGRect(x: at(0.2, 0).x, y: at(0, 0.31).y, width: at(0.6, 0).x - at(0, 0).x, height: at(0, 0.08).y - at(0, 0).y)), seconds: 1.2) }
            look()
            try changes { try tap("Undo") }
        }
        step("only the highlighter") {
            try plainPen("Highlighter")
            try draw([at(0.25, 0.36), at(0.75, 0.36)])
            look("highlighter over ink")
            try eraser("Whole stroke")
            try tap("Erase highlighter only"); closeSheet()
            try changes { try draw([at(0.5, 0.3), at(0.5, 0.4)]) }
            look("highlighter erased")
            try eraser("Whole stroke"); try tap("Erase highlighter only"); closeSheet()
            try plainPen()
        }
        step("lay a tape") {
            try tap("Cover tape")
            try changes { try draw([at(0.3, 0.42), at(0.6, 0.48)]) }
            look()
        }
        step("tape settings") {
            if !isThere("Freehand") { try tap("Cover tape") }
            _ = try see("Freehand"); look()
            try tap("Freehand"); closeSheet()
            try changes { try draw([at(0.3, 0.55), at(0.5, 0.58), at(0.7, 0.55)]) }
            look("freehand tape")
        }
        step("show under the tapes") { try tap("Cover tape"); try changes { try tap("Show everything under tapes") }; look() }
        step("cover them again") { try tap("Cover tape"); try changes { try tap("Cover everything again") }; look() }
        step("a tap uncovers one tape") { try changes { touch(at(0.45, 0.45)) }; look(); try changes { touch(at(0.45, 0.45)) } }
        step("every setting of the tape") {
            try tap("Cover tape")
            _ = try see("Freehand")
        }
        tryAll("tape sheet", in: CGRect(x: 0, y: screen.height * 0.25, width: screen.width, height: screen.height * 0.75), except: ["Show everything", "Cover everything"], pushes: 2)
        step("close the tape sheet") { closeSheet() }
        step("only the tape") {
            try eraser("Whole stroke")
            try tap("Erase cover tape only"); closeSheet()
            try changes { try draw([at(0.45, 0.4), at(0.45, 0.5)]) }
            look()
            try eraser("Whole stroke"); try tap("Erase cover tape only"); closeSheet()
        }
        step("clear this page") {
            try eraser("Whole stroke")
            try changes { try tap("Clear this page"); pause(1) }
            look()
            try changes { try tap("Undo") }
        }
    }

    private func select() throws {
        try tap("Lasso select")
        if isThere("Just touch") { closeSheet() }
        let a = at(0.22, 0.2), b = at(0.78, 0.3)
        try draw(loop(CGRect(x: a.x, y: a.y, width: b.x - a.x, height: b.y - a.y)), seconds: 1.4)
        _ = try see("Delete selection")
    }

    func test4Lasso() throws {
        start()
        step("make a note to select in") { try newNote("Lasso", ["Blank"]); try plainPen(); try fill() }
        for way in ["Just touch", "Circle whole"] {
            step("lasso: \(way)") {
                try tap("Lasso select")
                if !isThere(way) { try tap("Lasso select") }
                try tap(way); look("lasso sheet \(way)"); closeSheet()
                // A loop round a part of the first line.
                let a = at(0.2, 0.21), b = at(0.45, 0.29)
                try draw(loop(CGRect(x: a.x, y: a.y, width: b.x - a.x, height: b.y - a.y)), seconds: 1.2)
                look()
                try check(isThere("Delete selection") == (way == "Just touch"), "a line that is only touched is \(way == "Just touch" ? "not selected" : "selected")")
                clear()
            }
        }
        step("select a line") { try select(); look() }
        step("copy and paste it") {
            try tap("Copy selection")
            clear()
            try insert("Paste drawing")
            look()
            try check(isThere("Delete selection") || isThere("Undo"), "nothing was pasted")
        }
        step("cut") { clear(); try select(); try changes { try tap("Cut selection") }; look(); try changes { try tap("Undo") } }
        step("delete") { clear(); try select(); try changes { try tap("Delete selection") }; try changes { try tap("Undo") } }
        step("recolour") {
            clear(); try select()
            try tap("Recolour selection"); look()
            let swatches = spots().filter { ($0.kind == .button || $0.kind == .radioButton) && $0.frame.minY > screen.height * 0.3 && $0.label.contains("red") }
            if let red = swatches.first { touch(red.middle) }
            closeSheet(); look()
        }
        for (entry, changing) in [("Duplicate", true), ("Straighten", true), ("Send to back", false), ("Bring to front", false)] {
            step("selection: \(entry)") {
                clear(); try select()
                try tap("More for the selection"); look()
                if changing { try changes { try tap(entry) } } else { try tap(entry) }
                look()
            }
        }
        step("move a selection") {
            clear(); try select()
            try changes { try draw([at(0.5, 0.25), at(0.5, 0.65)], seconds: 0.8) }
            look()
            try changes { try tap("Undo") }
        }
        step("handles of a selection") {
            clear(); try select()
            for spot in spots().filter({ $0.id.contains("selection") || $0.label.contains("andle") }) { say("COUNT", "handle", "\(spot.id) \(spot.label) \(spot.frame)") }
            look()
        }
        step("clear the selection") { try tap("Clear selection"); try gone("Delete selection") }
    }

    func test5RulerShapesBar() throws {
        start()
        step("make a note for the ruler") { try newNote("Ruler and shapes", ["Blank"]); try plainPen() }
        step("ruler on") { try changes { try tap("Ruler") }; look() }
        step("a line along the ruler") { try changes { try draw(wave(from: at(0.3, 0.495), to: at(0.7, 0.495), height: 5)) }; look() }
        step("move the ruler") { try changes { try drawAll([[at(0.45, 0.54), at(0.45, 0.7)], [at(0.6, 0.54), at(0.6, 0.62)]]) }; look() }
        step("ruler off") { try changes { try tap("Ruler") } }
        step("shapes on") {
            if try !see("Snap shapes").on { try tap("Snap shapes") }
            try tap("Snap shapes")
            _ = try see("Snap shapes when you hold the pen"); look()
            closeSheet()
        }
        step("a circle snaps") {
            let a = at(0.3, 0.15)
            try draw(loop(CGRect(x: a.x, y: a.y, width: 190, height: 170)), seconds: 1.2, hold: 1.6)
            look()
        }
        step("a box snaps") {
            let a = at(0.55, 0.62), side = 150.0
            let corners = [a, CGPoint(x: a.x + side, y: a.y + 3), CGPoint(x: a.x + side - 4, y: a.y + side), CGPoint(x: a.x + 2, y: a.y + side - 3), a]
            var path: [CGPoint] = []
            for (one, next) in zip(corners, corners.dropFirst()) { for i in 0..<12 { let t = Double(i) / 12; path.append(CGPoint(x: one.x + (next.x - one.x) * t, y: one.y + (next.y - one.y) * t)) } }
            path.append(a)
            try draw(path, seconds: 1.6, hold: 1.6)
            look()
        }
        step("shape settings") { try tap("Snap shapes"); _ = try see("How long to hold") }
        tryAll("shape sheet", in: CGRect(x: 0, y: screen.height * 0.4, width: screen.width, height: screen.height * 0.6), pushes: 0)
        step("close the shape sheet") { closeSheet() }
        step("finger drawing off: a finger moves the page") {
            try tap("toolbar-finger-drawing"); look()
            pause(0.5)
            try draw(wave(from: at(0.3, 0.7), to: at(0.7, 0.7)))
            look("a finger with drawing off")
            try tap("toolbar-finger-drawing")
        }
        for place in ["At the top", "On the left", "On the right", "Floating", "At the bottom"] {
            step("toolbar \(place)") {
                try tap("toolbar-handle"); if place == "At the top" { look("toolbar menu") }
                try tap(place); look()
                _ = try see("Lasso select")
                try writes("writing with the toolbar \(place)")
            }
        }
        step("drag the toolbar to the top") {
            // From the side: begun at the bottom, a simulator takes it for its own swipe and makes the window small.
            try tap("toolbar-handle"); try tap("On the left"); pause(1)
            let grip = try see("toolbar-handle")
            try draw([grip.middle, grip.middle, at(0.4, 0.6), at(0.4, 0.4), CGPoint(x: screen.midX, y: paper.minY + 10)], seconds: 1.6, hold: 0.3)
            look()
            try check(try see("toolbar-handle").frame.midY < screen.height * 0.4, "it did not go to the top")
            try tap("toolbar-handle"); try tap("At the bottom")
        }
    }
}
