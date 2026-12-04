#pragma once

// Fatal-error helper and the "libmpv is initialized" guard shared by the JNI sources.
// (No logging: failures simply terminate the process.)

__attribute__((noreturn)) void die(const char *msg);

// A call that arrives after the player was torn down (late UI callback, closing player) is
// ignored. It must never terminate the whole app.
#define CHECK_MPV_INIT_VOID() do { \
	if (__builtin_expect(!g_mpv, 0)) \
        return; \
	} while (0)

#define CHECK_MPV_INIT_RET(value) do { \
	if (__builtin_expect(!g_mpv, 0)) \
        return (value); \
	} while (0)
