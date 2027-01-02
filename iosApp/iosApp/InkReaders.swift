import Foundation
import NoteAppKit

/// What reads handwriting in this build: Google's reader, a stand-in where the app is tried on a Mac that has no part of Google's
/// library, or nothing when the app was put together without it.
enum InkReaders {
    static func ofThisBuild() -> InkReader? {
        #if canImport(MLKitDigitalInkRecognition)
        return GoogleReader()
        #elseif targetEnvironment(simulator)
        return StandInReader()
        #else
        return nil
        #endif
    }
}

#if canImport(MLKitDigitalInkRecognition)
/// Hands Google's reader to the shared part.
final class GoogleReader: NSObject, InkReader {
    private let ink = GoogleInk()

    func isThere(language: String) -> Bool { ink.isThere(language) }

    func fetch(language: String, done: @escaping (KotlinBoolean) -> Void) { ink.fetch(language) { done(KotlinBoolean(bool: $0)) } }

    func delete(language: String, done: @escaping () -> Void) { ink.delete(language, done: done) }

    func read(line: InkLine, language: String, done: @escaping ([String], String?) -> Void) {
        let strokes = (0..<line.strokes).map { stroke in
            (0..<line.points(stroke: stroke)).map { point in
                GoogleInk.Point(x: line.x(stroke: stroke, point: point), y: line.y(stroke: stroke, point: point), millis: Int(line.millis(stroke: stroke, point: point)))
            }
        }
        ink.read(strokes, width: line.width, height: line.height, language: language) { answer in
            switch answer {
            case .success(let readings): done(readings, nil)
            case .failure(let trouble): done([], "\(trouble)")
            }
        }
    }
}
#elseif targetEnvironment(simulator)
/// Reads nothing: it says how many strokes it was given. So every button can be tried without Google's library. German cannot be
/// fetched, for what the app says then.
final class StandInReader: NSObject, InkReader {
    private var here: Set<String> = []

    func isThere(language: String) -> Bool { here.contains(language) }

    func fetch(language: String, done: @escaping (KotlinBoolean) -> Void) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [self] in
            if language != "de" { here.insert(language) }
            done(KotlinBoolean(bool: language != "de"))
        }
    }

    func delete(language: String, done: @escaping () -> Void) {
        here.remove(language)
        done()
    }

    func read(line: InkLine, language: String, done: @escaping ([String], String?) -> Void) {
        let points = (0..<line.strokes).reduce(0) { $0 + line.points(stroke: $1) }
        if isThere(language: language), points > 0 { done(["standin \(line.strokes)", "other"], nil) } else { done([], "no model or nothing written") }
    }
}
#endif
