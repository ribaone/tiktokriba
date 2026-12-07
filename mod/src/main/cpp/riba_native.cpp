// TikTok Riba native bridge.
//
// The whole of the native side: start LSPlant once, when the library is loaded,
// and hand four of its calls to app.riba.hook.NativeBridge. Every decision about
// what to hook and what to do in a hook lives in Kotlin.

#include <android/api-level.h>
#include <android/log.h>
#include <jni.h>

#include <dobby.h>
#include <lsplant.hpp>
#include <xdl.h>

#include <string>
#include <string_view>

#define TAG "Riba"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

bool g_ready = false;

void *InlineHook(void *target, void *replacement) {
    void *original = nullptr;
    return DobbyHook(target, replacement, &original) == RS_SUCCESS ? original : nullptr;
}

bool InlineUnhook(void *target) { return DobbyDestroy(target) == RT_SUCCESS; }

// libart.so keeps most of what LSPlant needs out of .dynsym; xDL also reads
// .symtab and the compressed .gnu_debugdata. xdl_dsym already accepts the
// compiler's ".__uniq.N" / ".llvm.N" suffixes, which is all the prefix lookup
// LSPlant asks for (one static function whose name gets such a suffix).
void *ResolveArt(void *art, std::string_view name) {
    const std::string symbol(name);
    if (void *sym = xdl_sym(art, symbol.c_str(), nullptr)) return sym;
    return xdl_dsym(art, symbol.c_str(), nullptr);
}

bool StartLsplant(JNIEnv *env) {
    void *art = xdl_open("libart.so", XDL_DEFAULT);
    if (art == nullptr) {
        LOGE("libart.so is not loaded?");
        return false;
    }
    const lsplant::InitInfo info{
        .inline_hooker = InlineHook,
        .inline_unhooker = InlineUnhook,
        .art_symbol_resolver = [art](std::string_view s) { return ResolveArt(art, s); },
        .art_symbol_prefix_resolver = [art](std::string_view s) { return ResolveArt(art, s); },
        .generated_class_name = "RibaHooker_",
        .generated_source_name = "Riba",
        // LSPlant's own allocator for the trampolines it writes is fine.
        .executable_memory_allocator = {},
        .executable_memory_recycler = {},
    };
    const bool ok = lsplant::Init(env, info);
    xdl_close(art);  // Init has resolved everything it needs by now
    return ok;
}

// Lets the mod's own reflection see the framework's non-SDK members (for example
// ContentResolver's provider lookups). Must run where the JNIEnv is trusted,
// i.e. in JNI_OnLoad. Android 9+ only; earlier versions have no such policy.
bool OpenHiddenApis(JNIEnv *env) {
    if (android_get_device_api_level() < 28) return true;
    jclass runtime = env->FindClass("dalvik/system/VMRuntime");
    jmethodID get = runtime ? env->GetStaticMethodID(runtime, "getRuntime", "()Ldalvik/system/VMRuntime;") : nullptr;
    jmethodID exempt = runtime ? env->GetMethodID(runtime, "setHiddenApiExemptions", "([Ljava/lang/String;)V") : nullptr;
    if (get == nullptr || exempt == nullptr) {
        env->ExceptionClear();
        return false;
    }
    jobject vm = env->CallStaticObjectMethod(runtime, get);
    jobjectArray all = env->NewObjectArray(1, env->FindClass("java/lang/String"), env->NewStringUTF("L"));
    env->CallVoidMethod(vm, exempt, all);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return true;
}

jobject JNICALL Hook(JNIEnv *env, jclass, jobject target, jobject hooker, jobject callback) {
    if (!g_ready) return nullptr;
    return lsplant::Hook(env, target, hooker, callback);
}

jboolean JNICALL Unhook(JNIEnv *env, jclass, jobject target) {
    return g_ready && lsplant::UnHook(env, target);
}

jboolean JNICALL Deoptimize(JNIEnv *env, jclass, jobject target) {
    return g_ready && lsplant::Deoptimize(env, target);
}

jboolean JNICALL IsReady(JNIEnv *, jclass) { return g_ready; }

const JNINativeMethod kMethods[] = {
    {"hook", "(Ljava/lang/reflect/Member;Ljava/lang/Object;Ljava/lang/reflect/Method;)Ljava/lang/Object;",
     reinterpret_cast<void *>(Hook)},
    {"unhook", "(Ljava/lang/reflect/Member;)Z", reinterpret_cast<void *>(Unhook)},
    {"deoptimize", "(Ljava/lang/reflect/Member;)Z", reinterpret_cast<void *>(Deoptimize)},
    {"isReady", "()Z", reinterpret_cast<void *>(IsReady)},
};

}  // namespace

// Called by System.loadLibrary. LSPlant must be initialised here: a JNIEnv in
// JNI_OnLoad is not subject to the hidden API policy.
extern "C" __attribute__((visibility("default"))) jint JNI_OnLoad(JavaVM *vm, void *) {
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;

    jclass bridge = env->FindClass("app/riba/hook/NativeBridge");
    if (bridge == nullptr) return JNI_ERR;
    if (env->RegisterNatives(bridge, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) {
        return JNI_ERR;
    }

    if (!OpenHiddenApis(env)) LOGE("could not lift the hidden API policy");
    g_ready = StartLsplant(env);
    if (g_ready) {
        LOGI("LSPlant is ready");
    } else {
        LOGE("LSPlant failed to start; the mod will run without hooks");
    }
    return JNI_VERSION_1_6;
}
