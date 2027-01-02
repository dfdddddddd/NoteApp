import UIKit

/// An app with nothing in it but Google's reader.
@main
final class ReaderApp: UIResponder, UIApplicationDelegate {
    #if canImport(MLKitDigitalInkRecognition)
    static let ink = GoogleInk()
    #endif
}
