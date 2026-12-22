#include "Clearwing.h"

#include "java/lang/Runnable.h"
#include "java/lang/Thread.h"
#include "java/lang/StackTraceElement.h"
#include "java/lang/String.h"
#include "java/lang/Object.h"
#include "java/lang/Throwable.h"

#include <cstring>
#include <thread>

void platformThreadStart(const char *name);
void note(const char *format, ...);
extern std::vector<std::string> programArguments;

extern "C" {

void threadEntrypoint(jcontext ctx, jthread thread) {
    attachThread(ctx);
    // The name is only a constant for the threads that matter here
    platformThreadStart(thread->F_name ? stringToNative(ctx, (jstring) thread->F_name) : nullptr);

    try {
        jtype frame[1];
        FrameInfo frameInfo { "java/lang/Thread:threadEntrypoint", 1 };
        FrameGuard frameRef{ ctx, &frameInfo, frame };

        leaveBlocked(ctx);
        thread->F_started = true;
        thread->F_alive = true;

        tryCatch(ctx, [&]{
            if (thread->F_entrypoint) {
                frame[0].o = (jobject) createArray(ctx, &class_java_lang_String, (int) programArguments.size());
                for (size_t i = 0; i < programArguments.size(); i++)
                    ((jobject *) ((jarray) frame[0].o)->data)[i] = (jobject) stringFromNative(ctx, programArguments[i].c_str());
                ((main_ptr) thread->F_entrypoint)(ctx, frame[0].o);
            }
            else
                invokeVirtual<func_java_lang_Thread_run, VTABLE_java_lang_Thread_run>(ctx, (jobject)thread);
        }, &class_java_lang_Throwable, [&](jobject ex){
            // Todo: Default handlers
            tryCatch(ctx, [&] {
                auto throwable = (java_lang_Throwable *)ex;
                if (throwable->F_message)
                    printf("Uncaught Exception: %s\n", stringToNative(ctx, (jstring)throwable->F_message));
                INVOKE_VIRTUAL(java_lang_Throwable_printStackTrace, ex);
                fflush(stdout);
                note("a thread ended with the error above");
            }, &class_java_lang_Throwable, [&](jobject) {});
        });
    } catch (ExitException &) { }

    // Whoever joins this thread waits on its monitor. Nothing here may throw: the program may be closing.
    {
        auto monitor = monitorOf((jobject) thread);
        std::lock_guard<std::mutex> lock(monitor->conditionMutex);
        thread->F_alive = false;
        monitor->condition.notify_all();
    }
    unprotectObject((jobject)thread);
    ctx->dead = true;
    enterBlocked(ctx);
}

jobject SM_java_lang_Thread_currentThread_R_java_lang_Thread(jcontext ctx) {
    return (jobject) ctx->thread;
}

void SM_java_lang_Thread_sleepImpl_long_int(jcontext ctx, jlong millis, jint nanos) {
    auto end = std::chrono::steady_clock::now() + std::chrono::milliseconds(millis) + std::chrono::nanoseconds(nanos);
    interruptedCheck(ctx);
    auto thread = (jobject) ctx->thread;
    while (true) {
        auto left = std::chrono::duration_cast<std::chrono::nanoseconds>(end - std::chrono::steady_clock::now()).count();
        if (left <= 0) break;
        monitorEnter(ctx, thread);
        tryFinally([&] {
            M_java_lang_Object_wait_long_int(ctx, thread, left / 1000000, (int) (left % 1000000));
        }, [&] {
            monitorExit(ctx, thread);
        });
    }
    interruptedCheck(ctx);
}

void M_java_lang_Thread_start(jcontext ctx, jobject self) {
    auto newContext = createContext();
    auto thread = (jthread) self;
    protectObject((jobject)thread);
    thread->F_nativeContext = (intptr_t) newContext;
    newContext->thread = thread;
    thread->F_started = true;
    thread->F_alive = true; // Already here, for a join right after the start
    newContext->suspended = true; // Until it runs
    newContext->nativeThread = new std::thread;
    *newContext->nativeThread = std::thread(threadEntrypoint, newContext, thread);
}

void M_java_lang_Thread_interrupt(jcontext ctx, jobject self) {
    auto threadCtx = (jcontext) ((jthread) NULL_CHECK(self))->F_nativeContext;
    if (!threadCtx) return;
    threadCtx->lock.lock();
    threadCtx->thread->F_interrupted = true;
    if (threadCtx->blockedBy) {
        auto monitor = monitorOf(threadCtx->blockedBy);
        std::lock_guard<std::mutex> lock(monitor->conditionMutex);
        monitor->condition.notify_all();
    }
    threadCtx->lock.unlock();
}

void M_java_lang_Thread_finalize(jcontext ctx, jobject selfObj) {
    auto self = (jthread) selfObj;
    auto context = (jcontext) self->F_nativeContext;
    if (!context) return; // Never started
    context->nativeThread->join();
    delete context->nativeThread;
    destroyContext(context);
}

jobject M_java_lang_Thread_getStackTrace_R_Array1_java_lang_StackTraceElement(jcontext ctx, jobject self) {
    jtype frame[4];
    memset((void *) frame, 0, sizeof(frame));
    FrameInfo frameInfo { "java/lang/Thread:getStackTrace", sizeof(frame) / sizeof(jtype) };
    FrameGuard frameRef{ ctx, &frameInfo, frame };

    jarray trace = createArray(ctx, &class_java_lang_StackTraceElement, ctx->stackDepth);
    frame[0].o = (jobject)trace;

    for (int i = 0; i < ctx->stackDepth; i++) {
        auto stackFrame = &ctx->frames[i];
        auto info = stackFrame->info;
        std::string_view method = info->method ? info->method : "";
        auto separator = method.find(':');
        frame[1].o = (jobject)stringFromNative(ctx, separator != std::string_view::npos ? method.substr(0, separator) : "Unknown");
        frame[2].o = (jobject)stringFromNative(ctx, separator != std::string_view::npos ? method.substr(separator + 1) : "unknown");
        frame[3].o = frame[1].o;
        int lineNumber = stackFrame->location >= 0 && stackFrame->location < info->locationCount ? info->locations[stackFrame->location].lineNumber : -1;
        ((jobject *)trace->data)[ctx->stackDepth - 1 - i] = constructObject<&class_java_lang_StackTraceElement, init_java_lang_StackTraceElement_java_lang_String_java_lang_String_java_lang_String_int>(ctx, frame[1].o, frame[2].o, frame[3].o, lineNumber);
    }
    return frame[0].o;
}

}
