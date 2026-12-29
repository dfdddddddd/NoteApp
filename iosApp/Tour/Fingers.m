#import "Fingers.h"

@interface NSObject (NoteAppTour)
- (id)initForTouchAtPoint:(CGPoint)point offset:(double)offset;
- (void)moveToPoint:(CGPoint)point atOffset:(double)offset;
- (void)liftUpAtOffset:(double)offset;
- (id)initWithName:(NSString *)name interfaceOrientation:(NSInteger)orientation;
- (void)addPointerEventPath:(id)path;
- (id)eventSynthesizer;
- (void)synthesizeEvent:(id)event completion:(void (^)(BOOL, NSError *))completion;
@end

@implementation Fingers
+ (NSString *)draw:(NSArray<NSArray<NSValue *> *> *)paths seconds:(double)seconds hold:(double)hold {
    Class pathKind = NSClassFromString(@"XCPointerEventPath");
    Class recordKind = NSClassFromString(@"XCSynthesizedEventRecord");
    if (!pathKind || !recordKind) return @"this Xcode has no XCPointerEventPath";
    id record = [[recordKind alloc] initWithName:@"NoteApp tour" interfaceOrientation:UIInterfaceOrientationPortrait];
    for (NSArray<NSValue *> *points in paths) {
        id path = [[pathKind alloc] initForTouchAtPoint:points.firstObject.CGPointValue offset:0];
        double step = points.count > 1 ? seconds / (points.count - 1) : 0;
        for (NSUInteger i = 1; i < points.count; i++) [path moveToPoint:points[i].CGPointValue atOffset:0.02 + step * i];
        [path liftUpAtOffset:0.05 + seconds + hold];
        [record addPointerEventPath:path];
    }
    id synthesizer = [(id)XCUIDevice.sharedDevice eventSynthesizer];
    if (!synthesizer) return @"this Xcode has no event synthesizer";
    __block NSString *wrong = nil;
    dispatch_semaphore_t done = dispatch_semaphore_create(0);
    [synthesizer synthesizeEvent:record completion:^(BOOL good, NSError *error) {
        if (!good) wrong = error.localizedDescription ?: @"the fingers did not move";
        dispatch_semaphore_signal(done);
    }];
    NSDate *until = [NSDate dateWithTimeIntervalSinceNow:seconds + hold + 20];
    while (dispatch_semaphore_wait(done, DISPATCH_TIME_NOW)) {
        if (until.timeIntervalSinceNow < 0) return @"the fingers never finished";
        [NSRunLoop.currentRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
    }
    return wrong;
}
@end
