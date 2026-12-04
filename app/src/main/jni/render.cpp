#include <jni.h>

#include <mpv/client.h>

#include "jni_utils.h"
#include "common.h"
#include "globals.h"

extern "C" {
    jni_func(void, attachSurface, jobject surface_);
    jni_func(void, detachSurface);
};

static jobject surface;

jni_func(void, attachSurface, jobject surface_) {
    CHECK_MPV_INIT_VOID();

    if (surface)
        env->DeleteGlobalRef(surface);
    surface = env->NewGlobalRef(surface_);
    if (!surface)
        die("invalid surface provided");
    int64_t wid = reinterpret_cast<intptr_t>(surface);
    mpv_set_option(g_mpv, "wid", MPV_FORMAT_INT64, &wid);
}

jni_func(void, detachSurface) {
    if (g_mpv) {
        int64_t wid = 0;
        mpv_set_option(g_mpv, "wid", MPV_FORMAT_INT64, &wid);
    }

    if (surface) {
        env->DeleteGlobalRef(surface);
        surface = NULL;
    }
}
