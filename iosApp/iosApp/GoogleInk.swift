// Google's library is only there when CocoaPods has put it there, which it cannot for a simulator on a newer Mac. See docs/IPAD.md.
#if canImport(MLKitDigitalInkRecognition)
import Foundation
import MLKitCommon
import MLKitDigitalInkRecognition
import Network

/// Google's reader of handwriting, ML Kit Digital Ink Recognition. Nothing else touches it, and it knows nothing of the rest of the app, so
/// that the small test in `Reader` tries this very file. The answers come on the main thread, and nothing is asked from two threads at once.
final class GoogleInk {
    struct Point {
        let x: Float, y: Float
        let millis: Int
    }

    enum Trouble: Error { case noModel }

    private let connection = Connection()
    private let offline: (() -> Bool)?
    private var readers: [String: DigitalInkRecognizer] = [:]
    private var downloads: [String: Download] = [:]

    /// [offline] is for trying what happens without a network.
    init(offline: (() -> Bool)? = nil) { self.offline = offline }

    private func isOffline() -> Bool { offline?() ?? connection.isOffline }

    private func model(_ language: String) -> DigitalInkRecognitionModel? {
        DigitalInkRecognitionModelIdentifier(forLanguageTag: language).map { DigitalInkRecognitionModel(modelIdentifier: $0) }
    }

    func isThere(_ language: String) -> Bool {
        model(language).map { ModelManager.modelManager().isModelDownloaded($0) } ?? false
    }

    func fetch(_ language: String, done: @escaping (Bool) -> Void) {
        guard let model = model(language) else { return done(false) }
        if isThere(language) { return done(true) }
        if let underway = downloads[language] { return underway.waiting.append(done) }
        // Google would wait for a network without a word.
        if isOffline() { return DispatchQueue.main.async { done(false) } }
        let download = Download(model, isOffline: isOffline) { [weak self] here in
            let waiting = self?.downloads.removeValue(forKey: language)?.waiting ?? []
            waiting.forEach { $0(here) }
        }
        download.waiting.append(done)
        downloads[language] = download
        download.start()
    }

    func delete(_ language: String, done: @escaping () -> Void) {
        readers[language] = nil
        guard let model = model(language), isThere(language) else { return done() }
        ModelManager.modelManager().deleteDownloadedModel(model) { _ in DispatchQueue.main.async(execute: done) }
    }

    /// One line, measured from its own corner. The likeliest reading comes first; none at all means that it could not be read.
    func read(_ strokes: [[Point]], width: Float, height: Float, language: String, done: @escaping (Result<[String], Error>) -> Void) {
        guard let model = model(language), isThere(language) else { return done(.failure(Trouble.noModel)) }
        let reader = readers[language] ?? DigitalInkRecognizer.digitalInkRecognizer(options: DigitalInkRecognizerOptions(model: model))
        readers[language] = reader
        let ink = Ink(strokes: strokes.map { Stroke(points: $0.map { StrokePoint(x: $0.x, y: $0.y, t: $0.millis) }) })
        // What was written before is not known, and has to be said all the same.
        let about = DigitalInkRecognitionContext(preContext: "", writingArea: WritingArea(width: max(width, 1), height: max(height, 1)))
        reader.recognize(ink: ink, context: about) { result, error in
            let answer: Result<[String], Error> = error.map { .failure($0) } ?? .success(result?.candidates.map(\.text) ?? [])
            DispatchQueue.main.async { done(answer) }
        }
    }
}

private final class Connection {
    private let monitor = NWPathMonitor()
    private(set) var isOffline = false

    init() {
        monitor.pathUpdateHandler = { [weak self] path in self?.isOffline = path.status == .unsatisfied }
        monitor.start(queue: .main)
    }

    deinit { monitor.cancel() }
}

/// One model on its way. Google says how it ended to everybody, and nothing when the network goes away: then it is given up here. How far
/// it has come is not known in between, so a slow network is given time. What arrives after that is there all the same.
private final class Download {
    private static let withoutNetwork: TimeInterval = 20, atMost: TimeInterval = 600

    var waiting: [(Bool) -> Void] = []
    private let model: DigitalInkRecognitionModel
    private let isOffline: () -> Bool
    private let ended: (Bool) -> Void
    private var watchers: [NSObjectProtocol] = []
    private var timer: Timer?
    private let began = Date()
    private var lastOnline = Date()

    init(_ model: DigitalInkRecognitionModel, isOffline: @escaping () -> Bool, ended: @escaping (Bool) -> Void) {
        self.model = model
        self.isOffline = isOffline
        self.ended = ended
    }

    func start() {
        for (name, here) in [(Notification.Name.mlkitModelDownloadDidSucceed, true), (.mlkitModelDownloadDidFail, false)] {
            watchers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                guard let self, let which = note.userInfo?[ModelDownloadUserInfoKey.remoteModel.rawValue] as? DigitalInkRecognitionModel,
                      which.modelIdentifier.languageTag == self.model.modelIdentifier.languageTag else { return }
                self.end(here)
            })
        }
        // Whether mobile data may be used was asked before it came to this.
        _ = ModelManager.modelManager().download(model, conditions: ModelDownloadConditions(allowsCellularAccess: true, allowsBackgroundDownloading: false))
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.look() }
    }

    private func look() {
        if ModelManager.modelManager().isModelDownloaded(model) { return end(true) }
        let now = Date()
        if !isOffline() { lastOnline = now }
        if now.timeIntervalSince(lastOnline) > Self.withoutNetwork || now.timeIntervalSince(began) > Self.atMost { end(false) }
    }

    private func end(_ here: Bool) {
        guard timer != nil else { return }
        timer?.invalidate()
        timer = nil
        watchers.forEach(NotificationCenter.default.removeObserver)
        ended(here)
    }
}
#endif
