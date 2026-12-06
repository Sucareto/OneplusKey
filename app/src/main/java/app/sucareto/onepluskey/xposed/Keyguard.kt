package app.sucareto.onepluskey.xposed

import android.app.KeyguardManager
import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import java.util.concurrent.atomic.AtomicBoolean

internal object Keyguard {
    private const val CALLBACK_CLASS = "com.android.internal.policy.IKeyguardDismissCallback"
    private const val SERVICE_MANAGER_CLASS = "android.os.ServiceManager"
    private const val WINDOW_SERVICE = "window"
    private const val DISMISS_METHOD = "dismissKeyguard"

    fun isLocked(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    fun dismissThen(onUnlocked: () -> Unit): Boolean = runCatching {
        val loader = Binder::class.java.classLoader
        val callbackClass = Class.forName(CALLBACK_CLASS, false, loader)
        val stubClass = Class.forName("$CALLBACK_CLASS\$Stub", false, loader)
        val successCode = Reflect.getStatic(stubClass, "TRANSACTION_onDismissSucceeded") as Int
        val handler = Handler(Looper.myLooper() ?: Looper.getMainLooper())
        val fired = AtomicBoolean(false)
        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == successCode) {
                    if (fired.compareAndSet(false, true)) handler.post(onUnlocked)
                } else if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
                    Log.i("Keyguard dismiss not completed (code $code)")
                }
                return true
            }
        }
        val callback = stubClass.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        val window = Class.forName(SERVICE_MANAGER_CLASS)
            .getMethod("getService", String::class.java)
            .invoke(null, WINDOW_SERVICE)!!
        window.javaClass.getMethod(DISMISS_METHOD, callbackClass, CharSequence::class.java)
            .invoke(window, callback, null)
        true
    }.getOrElse {
        Log.w("Keyguard dismiss failed", it)
        false
    }
}
