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
