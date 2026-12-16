#import <AppKit/AppKit.h>
#import <CoreServices/CoreServices.h>
#import <dispatch/dispatch.h>
#include <jni.h>

static JavaVM *javaVM;
static jclass javaHandler;
static jmethodID reopen;
static NSTimeInterval lastActivation;
static NSTimeInterval inactiveReopen;

// Launch Services can deliver an unannotated reopen just after activating Chat.
static const NSTimeInterval activationWindow = 0.3;

static NSArray<NSDictionary *> *mountedDiskImages(void) {
    NSTask *task = [[NSTask alloc] init];
    task.executableURL = [NSURL fileURLWithPath:@"/usr/bin/hdiutil"];
    task.arguments = @[@"info", @"-plist"];
    NSPipe *output = [NSPipe pipe];
    task.standardOutput = output;
    task.standardError = [NSFileHandle fileHandleWithNullDevice];
    if (![task launchAndReturnError:NULL]) {
        return @[];
    }
    NSData *data = [output.fileHandleForReading readDataToEndOfFile];
    [task waitUntilExit];
    if (task.terminationStatus != 0) {
        return @[];
    }
    id info = [NSPropertyListSerialization propertyListWithData:data
        options:NSPropertyListImmutable format:NULL error:NULL];
    return [info isKindOfClass:NSDictionary.class] ? info[@"images"] : @[];
}

static NSString *finishedInstallerVolume(NSDictionary *image, NSString *installedVersion) {
    if (![image[@"writeable"] isEqual:@NO]) {
        return nil;
    }
    NSString *imageName = [image[@"image-path"] lastPathComponent];
    for (NSDictionary *entity in image[@"system-entities"]) {
        NSString *mountPoint = entity[@"mount-point"];
        if (![mountPoint.stringByDeletingLastPathComponent isEqualToString:@"/Volumes"]) {
            continue;
        }
        NSString *bundle = [mountPoint stringByAppendingPathComponent:@"Chat.app"];
        NSBundle *installerApp = [NSBundle bundleWithPath:bundle];
        NSString *version = [installerApp objectForInfoDictionaryKey:@"CFBundleShortVersionString"];
        if ([installerApp.bundleIdentifier isEqualToString:@"io.github.jiangnanzhang.chat"]
                && version.length > 0
                && [imageName isEqualToString:[NSString stringWithFormat:@"Chat-%@.dmg", version]]
                && [version compare:installedVersion options:NSNumericSearch] != NSOrderedDescending) {
            return mountPoint;
        }
    }
    return nil;
}

static void ejectFinishedInstallers(void) {
    NSBundle *app = NSBundle.mainBundle;
    NSString *bundle = app.bundlePath.stringByStandardizingPath;
    NSString *userApplications = [NSHomeDirectory() stringByAppendingPathComponent:@"Applications/Chat.app"];
    if (![bundle isEqualToString:@"/Applications/Chat.app"] && ![bundle isEqualToString:userApplications]) {
        return;
    }
    NSString *version = [app objectForInfoDictionaryKey:@"CFBundleShortVersionString"];
    if (version.length == 0) {
        return;
    }
    for (NSDictionary *image in mountedDiskImages()) {
        NSString *volume = finishedInstallerVolume(image, version);
        if (volume != nil) {
            NSTask *detach = [[NSTask alloc] init];
            detach.executableURL = [NSURL fileURLWithPath:@"/usr/bin/hdiutil"];
            detach.arguments = @[@"detach", volume];
            detach.standardOutput = [NSFileHandle fileHandleWithNullDevice];
            detach.standardError = [NSFileHandle fileHandleWithNullDevice];
            if ([detach launchAndReturnError:NULL]) {
                [detach waitUntilExit];
            }
        }
    }
}

@interface ChatReopenHandler : NSObject
- (void)handleReopen:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply;
@end

@implementation ChatReopenHandler
- (void)handleReopen:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply {
    // The Dock can include the foreground state at the moment of the click.
    NSAppleEventDescriptor *wasFrontmost = [event paramDescriptorForKeyword:'frnt'];
    NSTimeInterval now = NSProcessInfo.processInfo.systemUptime;
    BOOL active = NSApp.active;
    BOOL justActivated = lastActivation > 0 && now - lastActivation < activationWindow;
    lastActivation = 0;
    BOOL openNew = active && (wasFrontmost ? wasFrontmost.booleanValue : !justActivated);
    if (!active) {
        inactiveReopen = now;
    }
    if (!openNew && NSApp.hidden) {
        [NSApp unhide:nil];
    }

    JNIEnv *env = NULL;
    jint status = (*javaVM)->GetEnv(javaVM, (void **)&env, JNI_VERSION_1_8);
    if (status == JNI_EDETACHED) {
        if ((*javaVM)->AttachCurrentThreadAsDaemon(javaVM, (void **)&env, NULL) != JNI_OK) {
            return;
        }
    } else if (status != JNI_OK) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, javaHandler, reopen, (jboolean)openNew);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
    }
    if (status == JNI_EDETACHED) {
        (*javaVM)->DetachCurrentThread(javaVM);
    }
}
@end

// JavaFX owns the application delegate. Listen for the reopen Apple event
// directly so that opening the bundle again works even with visible windows.
JNIEXPORT void JNICALL Java_chat_client_MacReopen_attach(JNIEnv *env, jclass type) {
    if (javaHandler != NULL) {
        return;
    }
    reopen = (*env)->GetStaticMethodID(env, type, "handleReopen", "(Z)V");
    if (reopen == NULL || (*env)->GetJavaVM(env, &javaVM) != JNI_OK) {
        return;
    }
    javaHandler = (*env)->NewGlobalRef(env, type);
    if (javaHandler == NULL) {
        return;
    }
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        ejectFinishedInstallers();
    });
    dispatch_async(dispatch_get_main_queue(), ^{
        static ChatReopenHandler *handler;
        handler = [[ChatReopenHandler alloc] init];
        [[NSNotificationCenter defaultCenter] addObserverForName:NSApplicationDidBecomeActiveNotification
            object:NSApp queue:nil usingBlock:^(NSNotification *notification) {
                NSTimeInterval now = NSProcessInfo.processInfo.systemUptime;
                // A reopen received before activation has already brought its window forward.
                lastActivation = inactiveReopen > 0 && now - inactiveReopen < activationWindow ? 0 : now;
                inactiveReopen = 0;
            }];
        [[NSAppleEventManager sharedAppleEventManager] setEventHandler:handler
            andSelector:@selector(handleReopen:withReplyEvent:)
            forEventClass:kCoreEventClass
            andEventID:kAEReopenApplication];
    });
}
