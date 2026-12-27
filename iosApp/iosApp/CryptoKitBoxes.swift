import CryptoKit
import Foundation
import NoteAppKit

/// AES-GCM for locked notes. The same bytes as on Android and on computers: what is encrypted, then the tag.
final class CryptoKitBoxes: NSObject, SealedBoxes {
    private static let tagBytes = 16

    func seal(key: Data, nonce: Data, about: Data, plain: Data) -> Data? {
        guard let nonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.seal(plain, using: SymmetricKey(data: key), nonce: nonce, authenticating: about)
        else { return nil }
        return box.ciphertext + box.tag
    }

    func open(key: Data, nonce: Data, about: Data, sealed: Data) -> Data? {
        guard sealed.count >= Self.tagBytes,
              let nonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.SealedBox(nonce: nonce, ciphertext: sealed.dropLast(Self.tagBytes), tag: sealed.suffix(Self.tagBytes))
        else { return nil }
        return try? AES.GCM.open(box, using: SymmetricKey(data: key), authenticating: about)
    }
}
