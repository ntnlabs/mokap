package sk.ntnlabs.kyberia.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sk.ntnlabs.kyberia.MokapApp
import sk.ntnlabs.kyberia.data.CheckTrigger
import sk.ntnlabs.kyberia.data.SessionGuard

/**
 * Strážca session: Android 100 minút nepustil kontrolu (Doze, menej používaná appka),
 * tak urobíme jednu sami, kým kyberia po 2 hodinách neodhlási.
 */
class SessionGuardReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as MokapApp).container
        val pending = goAsync()
        // Broadcast na pozadí má od Androidu limit (~60 s), potom je to ANR. Na pomalej sieti by kontrola (každá
        // požiadavka až 30 s) mohla trvať dlhšie – broadcast sa preto ukončí najneskôr po [BROADCAST_BUDGET_MS],
        // kontrola dobehne, ak ju Android nechá.
        val finished = AtomicBoolean(false)
        val finish = { if (finished.compareAndSet(false, true)) pending.finish() }
        val watchdog = scope.launch {
            delay(BROADCAST_BUDGET_MS)
            finish()
        }
        scope.launch {
            var ok = false
            try {
                ok = container.checker.run(CheckTrigger.KEEPALIVE)
            } finally {
                // Úspešné načítanie strážcu posunie samo; bez siete skús znova, len kým to ešte môže session zachrániť.
                if (!ok && container.auth.loggedIn.value) {
                    SessionGuard.retryAfter(container.diagnostics.current.lastOkMillis, System.currentTimeMillis())
                        ?.let(container.scheduler::touch)
                }
                finish()
                watchdog.cancel()
            }
        }
    }

    private companion object {
        const val BROADCAST_BUDGET_MS = 45_000L

        // Chyba v jednej kontrole nesmie zhodiť appku na pozadí.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    }
}
