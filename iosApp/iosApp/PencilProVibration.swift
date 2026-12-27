import NoteAppKit
import UIKit

/// A Pencil Pro gives a short tap in the hand when a drawn shape is put straight. Other Pencils cannot, and nothing happens.
final class PencilProVibration: NSObject, PencilVibration {
    /// Kept as what every iPad knows: the class itself came with iPadOS 17.5.
    private var made: AnyObject?

    func shapeSnapped(view: UIView, x: Double, y: Double) {
        guard #available(iOS 17.5, *) else { return }
        let generator = (made as? UICanvasFeedbackGenerator) ?? UICanvasFeedbackGenerator(view: view)
        made = generator
        generator.pathCompleted(at: CGPoint(x: x, y: y))
    }
}
