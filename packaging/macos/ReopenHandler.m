#import <Foundation/Foundation.h>
#import <CoreServices/CoreServices.h>
#import <dispatch/dispatch.h>
#include <jni.h>

static JavaVM *javaVM;
static jclass javaHandler;
static jmethodID reopen;

@interface ChatReopenHandler : NSObject
- (void)handleReopen:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply;
@end

@implementation ChatReopenHandler
- (void)handleReopen:(NSAppleEventDescriptor *)event withReplyEvent:(NSAppleEventDescriptor *)reply {
    JNIEnv *env = NULL;
    jint status = (*javaVM)->GetEnv(javaVM, (void **)&env, JNI_VERSION_1_8);
    if (status == JNI_EDETACHED) {
        if ((*javaVM)->AttachCurrentThreadAsDaemon(javaVM, (void **)&env, NULL) != JNI_OK) {
            return;
        }
    } else if (status != JNI_OK) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, javaHandler, reopen);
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
    reopen = (*env)->GetStaticMethodID(env, type, "openLoginWindow", "()V");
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
        [[NSAppleEventManager sharedAppleEventManager] setEventHandler:handler
            andSelector:@selector(handleReopen:withReplyEvent:)
            forEventClass:kCoreEventClass
            andEventID:kAEReopenApplication];
    });
}
