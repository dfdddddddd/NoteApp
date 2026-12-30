#import <XCTest/XCTest.h>

/// Draws with fingers along any path. XCTest itself can only drag in a straight line, and a loop round something
/// that is written, a circle or a scribble needs more. It asks the parts of XCTest that Apple does not describe;
/// that is all right in a test, which is never part of the app.
@interface Fingers : NSObject
/// Every path is a list of points in the window, for one finger each. All begin together and take `seconds`,
/// wait `hold` seconds at the end, and are lifted together. Says what went wrong, or nil.
+ (nullable NSString *)draw:(nonnull NSArray<NSArray<NSValue *> *> *)paths seconds:(double)seconds hold:(double)hold;
@end
