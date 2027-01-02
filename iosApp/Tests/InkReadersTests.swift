import NoteAppKit
import XCTest
@testable import NoteApp

/// This runs on a Mac without Google's library: the real one is tried in `Reader`.
final class InkReadersTests: XCTestCase {
    func testThereIsSomethingThatReads() {
        XCTAssertNotNil(InkReaders.ofThisBuild())
    }
}
