import NoteAppKit
import UIKit

/// Starts the app. Everything else is in Kotlin: see `NoteAppScreen` in `androidApp/src/iosMain`.
@main
final class NoteAppMain: UIResponder, UIApplicationDelegate {
    /// One for as long as the app runs, whatever becomes of its window.
    static let app = NoteAppScreen(boxes: CryptoKitBoxes(), reader: InkReaders.ofThisBuild(), vibration: PencilProVibration())
}

final class NotesScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let scene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: scene)
        window.rootViewController = WholeScreen(NoteAppMain.app.makeScreen())
        window.makeKeyAndVisible()
        self.window = window
        open(options.urlContexts)
    }

    func scene(_ scene: UIScene, openURLContexts contexts: Set<UIOpenURLContext>) { open(contexts) }

    private func open(_ contexts: Set<UIOpenURLContext>) {
        if let url = contexts.first(where: { $0.url.isFileURL || ["noteapp-live", "noteapp-pair"].contains($0.url.scheme ?? "") })?.url { NoteAppMain.app.open(url: url) }
    }
}

/// Holds the app's screen. The toolbar and the end of the page are where the system's own swipe from the bottom begins, so
/// that swipe has to be made twice: a line begun down there, or the toolbar being moved, does not put the app away.
final class WholeScreen: UIViewController {
    private let inside: UIViewController

    init(_ inside: UIViewController) {
        self.inside = inside
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not made from a file") }

    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { .bottom }
    override var childForStatusBarStyle: UIViewController? { inside }
    override var childForStatusBarHidden: UIViewController? { inside }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { inside.supportedInterfaceOrientations }

    override func viewDidLoad() {
        super.viewDidLoad()
        addChild(inside)
        inside.view.frame = view.bounds
        inside.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(inside.view)
        inside.didMove(toParent: self)
    }
}
