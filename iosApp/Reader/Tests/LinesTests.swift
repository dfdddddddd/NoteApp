@testable import Reader
import XCTest

/// Google's real library and its real models, on lines written by `write_lines.py`.
final class LinesTests: XCTestCase {
    private struct Line: Decodable {
        struct Stroke: Decodable { let x: [Float], y: [Float], millis: [Int] }
        let language: String, text: String, strokes: [Stroke]
    }

    private let ink = GoogleInk()

    private func lines() throws -> [Line] {
        let file = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "lines", withExtension: "json"))
        return try JSONDecoder().decode([Line].self, from: Data(contentsOf: file))
    }

    private func fetch(_ language: String, with ink: GoogleInk? = nil) -> Bool {
        let ended = expectation(description: "\(language) fetched")
        var here = false
        (ink ?? self.ink).fetch(language) { here = $0; ended.fulfill() }
        wait(for: [ended], timeout: 620)
        return here
    }

    private func delete(_ language: String) {
        let ended = expectation(description: "\(language) deleted")
        ink.delete(language) { ended.fulfill() }
        wait(for: [ended], timeout: 30)
    }

    private func read(_ line: Line) -> Result<[String], Error> {
        let ended = expectation(description: line.text)
        var answer: Result<[String], Error> = .success([])
        let strokes = line.strokes.map { s in s.x.indices.map { GoogleInk.Point(x: s.x[$0], y: s.y[$0], millis: s.millis[$0]) } }
        let width = line.strokes.flatMap(\.x).max() ?? 0, height = line.strokes.flatMap(\.y).max() ?? 0
        ink.read(strokes, width: width, height: height, language: line.language) { answer = $0; ended.fulfill() }
        wait(for: [ended], timeout: 60)
        return answer
    }

    func testEveryLanguageIsFetchedReadAndDeleted() throws {
        let lines = Dictionary(grouping: try lines(), by: \.language)
        for (language, lines) in lines.sorted(by: { $0.key < $1.key }) {
            delete(language)
            XCTAssertFalse(ink.isThere(language))
            guard case .failure = read(lines[0]) else { XCTFail("read without a model"); continue }

            let began = Date()
            XCTAssertTrue(fetch(language), "\(language) was not fetched")
            print(String(format: "READER %@ fetched in %.1f s", language, Date().timeIntervalSince(began)))
            for line in lines where ink.isThere(language) {
                let began = Date()
                let found = try read(line).get()
                print(String(format: "READER %@ in %.3f s: wrote '%@', read %@", language, Date().timeIntervalSince(began), line.text, "\(found.prefix(4))"))
                // A P and a p are the same in this print, and the marks beside ľ and ď are lost in Slovak: see `progress.md`.
                let same: String.CompareOptions = language == "sk" ? [.caseInsensitive, .diacriticInsensitive] : .caseInsensitive
                let best = found.first ?? ""
                XCTAssertTrue(best.compare(line.text, options: same) == .orderedSame, "read '\(best)'")
            }

            delete(language)
            XCTAssertFalse(ink.isThere(language))
        }
    }

    func testWithoutANetworkItIsGivenUpAtOnce() {
        delete("en")
        let began = Date()
        XCTAssertFalse(fetch("en", with: GoogleInk(offline: { true })))
        XCTAssertLessThan(Date().timeIntervalSince(began), 5)
        XCTAssertFalse(ink.isThere("en"))
    }

    func testALanguageThereIsNot() {
        XCTAssertFalse(ink.isThere("tlh"))
        XCTAssertFalse(fetch("tlh"))
    }
}
