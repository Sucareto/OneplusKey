package app.sucareto.onepluskey.xposed

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import app.sucareto.onepluskey.config.Protocol
import java.util.concurrent.atomic.AtomicBoolean

internal object ConfigReceiver {
    private val registered = AtomicBoolean(false)

    fun register(overlay: ConfigOverlay, backTap: BackTapService) {
        if (registered.get()) return
        val context = SystemContext.context ?: return
        if (!registered.compareAndSet(false, true)) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (!isFromModuleApp(ctx)) {
                    Log.w("Rejected config from uid=$sentFromUid")
                    return
                }
                when (intent.action) {
                    Protocol.ACTION_CONFIG -> runCatching {
                        val bundle = intent.getBundleExtra(Protocol.EXTRA_CONFIG) ?: return
                        overlay.replace(bundle.toMap())
                        backTap.refresh()
                        Log.i("Config updated (${bundle.size()} keys)")
                    }.onFailure { Log.w("Config update failed", it) }
                    Protocol.ACTION_BACK_TAP_QUERY -> runCatching {
                        val debugging = intent.getBooleanExtra(Protocol.EXTRA_DEBUGGING, false)
                        backTap.setDebugging(debugging)
                        if (debugging) reply(ctx, backTap.report())
                    }.onFailure { Log.w("Back tap report failed", it) }
                }
            }
        }
        val thread = HandlerThread("OnePlusKeyConfig").apply { start() }
        runCatching {
            context.registerReceiver(
                receiver,
                IntentFilter().apply {
                    addAction(Protocol.ACTION_CONFIG)
                    addAction(Protocol.ACTION_BACK_TAP_QUERY)
                },
                null,
                Handler(thread.looper),
                Context.RECEIVER_EXPORTED,
            )
            Log.i("Config receiver registered")
        }.onFailure {
            registered.set(false)
            thread.quitSafely()
            Log.w("Config receiver registration failed", it)
        }
    }

    private fun reply(context: Context, report: Bundle) {
        val intent = Intent(Protocol.ACTION_BACK_TAP_REPORT)
            .setPackage(Protocol.PACKAGE)
            .putExtras(report)
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
        context.sendBroadcast(intent, null, options)
    }

    private fun BroadcastReceiver.isFromModuleApp(context: Context): Boolean {
        val expected = runCatching { context.packageManager.getPackageUid(Protocol.PACKAGE, 0) }
            .getOrNull() ?: return false
        return sentFromUid == expected
    }

    @Suppress("DEPRECATION")
    private fun Bundle.toMap(): Map<String, Any?> = keySet().associateWith { get(it) }
}
