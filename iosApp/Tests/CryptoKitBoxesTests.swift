import XCTest
@testable import NoteApp

/// The values are what Java makes of the same: a note locked on Android has to open here.
final class CryptoKitBoxesTests: XCTestCase {
    private let boxes = CryptoKitBoxes()
    private let key = Data(0..<32)
    private let nonce = Data(100..<112)
    private let about = Data("about".utf8)
    private let sealed = Data([0x18, 0x74, 0xa4, 0x08, 0xba, 0x48, 0x3b, 0xf5, 0x5f, 0x14, 0x6f, 0xe9, 0xad,
                               0x9a, 0x50, 0x92, 0x9e, 0x54, 0x3d, 0x0e, 0xee, 0x3a, 0xd1, 0x06, 0x50])

    func testTheSameAsJava() {
        XCTAssertEqual(boxes.seal(key: key, nonce: nonce, about: about, plain: Data("Poznámka".utf8)), sealed)
        XCTAssertEqual(boxes.open(key: key, nonce: nonce, about: about, sealed: sealed), Data("Poznámka".utf8))
    }

    func testNothingElseOpensIt() {
        var changed = sealed
        changed[3] ^= 1
        XCTAssertNil(boxes.open(key: key, nonce: nonce, about: about, sealed: changed))
        XCTAssertNil(boxes.open(key: Data(1..<33), nonce: nonce, about: about, sealed: sealed))
        XCTAssertNil(boxes.open(key: key, nonce: nonce, about: Data(), sealed: sealed))
        XCTAssertNil(boxes.open(key: key, nonce: nonce, about: about, sealed: Data([1, 2, 3])))
    }

    func testAPieceOfSomethingLonger() {
        // Its first byte is not number 0, which is easily got wrong in Swift.
        let piece = (Data([9, 9, 9]) + sealed).dropFirst(3)
        XCTAssertEqual(boxes.open(key: key, nonce: nonce, about: about, sealed: piece), Data("Poznámka".utf8))
    }
}
