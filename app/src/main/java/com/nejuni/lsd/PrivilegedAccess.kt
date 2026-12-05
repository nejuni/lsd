package com.nejuni.lsd

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.topjohnwu.superuser.ipc.RootService as LibSuRootService
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/** Owns the optional Shizuku and root Binder connections used by [RootFile]. */
object PrivilegedAccess {
    const val OFF = "off"
    const val SHIZUKU = "shizuku"
    const val ROOT = "root"
    private const val PREFS = "lsd"
    private const val KEY_MODE = "privilegedMode"
    @Volatile private var app: Context? = null
    @Volatile private var service: IPrivilegedFileService? = null
    @Volatile private var binding = false
    @Volatile var status: String = "Not connected"
        private set
    @Volatile var onConnected: (() -> Unit)? = null
    @Volatile var mode: String = OFF
        private set

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = IPrivilegedFileService.Stub.asInterface(binder)
            binding = false
            status = if (mode == ROOT) "Root connected" else "Shizuku connected"
            onConnected?.invoke()
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; binding = false; status = "Disconnected" }
        override fun onBindingDied(name: ComponentName?) { service = null; binding = false; status = "Connection failed" }
        override fun onNullBinding(name: ComponentName?) { service = null; binding = false; status = "Connection failed" }
    }

    fun init(context: Context) {
        app = context.applicationContext
        mode = app!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, OFF) ?: OFF
        if (mode != OFF) connect()
    }

    @Synchronized fun connect() {
        val ctx = app ?: return
        if (binding || service != null || mode == OFF) return
        binding = true
        try {
            if (mode == SHIZUKU) {
                if (!Shizuku.pingBinder()) { binding = false; status = "Start Shizuku first"; return }
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    binding = false
                    status = "Shizuku permission required"
                    return
                }
                val args = Shizuku.UserServiceArgs(ComponentName(ctx, ShizukuFileService::class.java))
                    .daemon(false).processNameSuffix("privileged").version(1)
                Shizuku.bindUserService(args, connection)
            } else if (mode == ROOT) {
                LibSuRootService.bind(Intent(ctx, RootFileService::class.java), connection)
            }
        } catch (e: Throwable) {
            binding = false
            status = e.message ?: "Could not connect"
        }
    }

    fun setMode(context: Context, selected: String) {
        unbind()
        mode = selected
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, selected).apply()
        status = if (selected == OFF) "Disabled" else "Connecting…"
        connect()
    }

    fun requestShizukuPermission(onResult: (Boolean) -> Unit) {
        if (!Shizuku.pingBinder()) { status = "Start Shizuku first"; onResult(false); return }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { setMode(app!!, SHIZUKU); onResult(true); return }
        val requestCode = 4817
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(code: Int, result: Int) {
                Shizuku.removeRequestPermissionResultListener(this)
                val granted = code == requestCode && result == PackageManager.PERMISSION_GRANTED
                if (granted) setMode(app!!, SHIZUKU) else status = "Shizuku permission denied"
                onResult(granted)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        Shizuku.requestPermission(requestCode)
    }

    @Synchronized fun unbind() {
        val ctx = app ?: return
        try {
            if (mode == SHIZUKU) Shizuku.unbindUserService(
                Shizuku.UserServiceArgs(ComponentName(ctx, ShizukuFileService::class.java)).daemon(false).processNameSuffix("privileged").version(1), connection, true,
            ) else if (mode == ROOT) LibSuRootService.unbind(connection)
        } catch (_: Throwable) { }
        service = null
        binding = false
    }

    private fun api(): IPrivilegedFileService = service ?: throw IOException(status)
    fun flags(path: String) = try { api().flags(path) } catch (_: Throwable) { 0 }
    fun metadata(path: String) = try { api().metadata(path) } catch (_: Throwable) { longArrayOf(0, 0, 0) }
    fun canonicalPath(path: String) = try { api().canonicalPath(path) } catch (_: Throwable) { path }
    fun list(path: String): Array<File>? = try { api().list(path).map(::File).toTypedArray() } catch (_: Throwable) { null }
    fun mkdir(path: String) = try { api().mkdir(path) } catch (_: Throwable) { false }
    fun createFile(path: String) = try { api().createFile(path) } catch (_: Throwable) { false }
    fun delete(path: String) = try { api().delete(path) } catch (_: Throwable) { false }
    fun rename(from: String, to: String) = try { api().rename(from, to) } catch (_: Throwable) { false }
    fun setLastModified(path: String, time: Long) = try { api().setLastModified(path, time) } catch (_: Throwable) { false }
    fun openRead(path: String) = FileInputStream(api().openRead(path).fileDescriptor)
    fun openWrite(path: String) = FileOutputStream(api().openWrite(path).fileDescriptor)
    fun enabled() = mode != OFF && service != null
}
