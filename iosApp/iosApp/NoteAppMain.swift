import NoteAppKit
import UIKit

/// Starts the app. Everything else is in Kotlin: see `NoteAppScreen` in `androidApp/src/iosMain`.
@main
final class NoteAppMain: UIResponder, UIApplicationDelegate {
    /// One for as long as the app runs, whatever becomes of its window.
    static let app = NoteAppScreen(boxes: CryptoKitBoxes(), vibration: PencilProVibration())
}

final class NotesScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = NoteAppMain.app.makeScreen()
        window.makeKeyAndVisible()
        self.window = window
        open(options.urlContexts)
    }

    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) { open(contexts) }

    private func open(_ contexts: Set<UIOpenURLContext>) {
        if let url = contexts.first(where: { $0.url.isFileURL || ["noteapp-live", "noteapp-pair"].contains($0.url.scheme ?? "") })?.url { NoteAppMain.app.open(url: url) }
    }
}
