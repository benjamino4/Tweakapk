package dev.tuner.app.core.curve

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import kotlinx.serialization.json.Json

sealed interface HookStatus {
    data class Available(
        val version: String,
        val activeCurve: String? = null,
    ) : HookStatus

    data class Unavailable(val reason: String) : HookStatus

    val isAvailable: Boolean
        get() = this is Available
}

/**
 * IPC contract for an optional companion LSPosed module that applies exact response curves
 * at the input dispatch layer. The hook module itself is external to this app; this bridge
 * only probes availability and dispatches SET_CURVE / CLEAR_CURVE / GET_STATUS commands.
 */
interface HookBridge {
    fun probe(): HookStatus
    fun setCurve(curve: CurveModel): Result<String>
    fun clearCurve(): Result<String>
    fun setHeadLevelConfig(configJson: String): Result<String> =
        Result.failure(UnsupportedOperationException(REASON_MISSING_MODULE))
    fun clearHeadLevelConfig(): Result<String> =
        Result.failure(UnsupportedOperationException(REASON_MISSING_MODULE))

    companion object {
        const val PROVIDER_AUTHORITY = "dev.tuner.hook.provider"
        val PROVIDER_URI: Uri get() = Uri.parse("content://$PROVIDER_AUTHORITY")

        const val CMD_SET_CURVE = "SET_CURVE"
        const val CMD_CLEAR_CURVE = "CLEAR_CURVE"
        const val CMD_SET_HEADLOCK = "SET_HEADLOCK"
        const val CMD_CLEAR_HEADLOCK = "CLEAR_HEADLOCK"
        const val CMD_GET_STATUS = "GET_STATUS"

        const val EXTRA_CURVE_JSON = "curve_json"
        const val EXTRA_HEADLOCK_JSON = "headlock_json"
        const val EXTRA_VERSION = "version"
        const val EXTRA_ACTIVE_CURVE = "active_curve"
        const val EXTRA_MESSAGE = "message"

        const val ACTION_HOOK_BROADCAST = "dev.tuner.hook.ACTION_COMMAND"
        const val REASON_MISSING_MODULE = "HOOK requires LSPosed module installed"
    }
}

class ContentProviderHookBridge(
    private val context: Context,
    private val json: Json,
) : HookBridge {

    override fun probe(): HookStatus {
        return runCatching {
            val reply: Bundle? = context.contentResolver.call(
                HookBridge.PROVIDER_URI,
                HookBridge.CMD_GET_STATUS,
                null,
                null,
            )
            if (reply == null) {
                HookStatus.Unavailable(HookBridge.REASON_MISSING_MODULE)
            } else {
                HookStatus.Available(
                    version = reply.getString(HookBridge.EXTRA_VERSION) ?: "1.0",
                    activeCurve = reply.getString(HookBridge.EXTRA_ACTIVE_CURVE),
                )
            }
        }.getOrElse {
            HookStatus.Unavailable(HookBridge.REASON_MISSING_MODULE)
        }
    }

    override fun setCurve(curve: CurveModel): Result<String> {
        val status = probe()
        if (status !is HookStatus.Available) {
            return Result.failure(IllegalStateException(HookBridge.REASON_MISSING_MODULE))
        }
        return runCatching {
            val payload = json.encodeToString(CurveModel.serializer(), curve)
            val extras = Bundle().apply {
                putString(HookBridge.EXTRA_CURVE_JSON, payload)
            }
            val reply = context.contentResolver.call(
                HookBridge.PROVIDER_URI,
                HookBridge.CMD_SET_CURVE,
                null,
                extras,
            )
            // Also notify optional broadcast listener
            context.sendBroadcast(
                Intent(HookBridge.ACTION_HOOK_BROADCAST).apply {
                    putExtra("cmd", HookBridge.CMD_SET_CURVE)
                    putExtra(HookBridge.EXTRA_CURVE_JSON, payload)
                },
            )
            reply?.getString(HookBridge.EXTRA_MESSAGE) ?: "CURVE_SENT"
        }
    }

    override fun clearCurve(): Result<String> {
        val status = probe()
        if (status !is HookStatus.Available) {
            return Result.failure(IllegalStateException(HookBridge.REASON_MISSING_MODULE))
        }
        return runCatching {
            val reply = context.contentResolver.call(
                HookBridge.PROVIDER_URI,
                HookBridge.CMD_CLEAR_CURVE,
                null,
                null,
            )
            context.sendBroadcast(
                Intent(HookBridge.ACTION_HOOK_BROADCAST).apply {
                    putExtra("cmd", HookBridge.CMD_CLEAR_CURVE)
                },
            )
            reply?.getString(HookBridge.EXTRA_MESSAGE) ?: "CURVE_CLEARED"
        }
    }

    override fun setHeadLevelConfig(configJson: String): Result<String> {
        val status = probe()
        if (status !is HookStatus.Available) {
            return Result.failure(IllegalStateException(HookBridge.REASON_MISSING_MODULE))
        }
        return runCatching {
            val extras = Bundle().apply {
                putString(HookBridge.EXTRA_HEADLOCK_JSON, configJson)
            }
            val reply = context.contentResolver.call(
                HookBridge.PROVIDER_URI,
                HookBridge.CMD_SET_HEADLOCK,
                null,
                extras,
            )
            context.sendBroadcast(
                Intent(HookBridge.ACTION_HOOK_BROADCAST).apply {
                    putExtra("cmd", HookBridge.CMD_SET_HEADLOCK)
                    putExtra(HookBridge.EXTRA_HEADLOCK_JSON, configJson)
                },
            )
            reply?.getString(HookBridge.EXTRA_MESSAGE) ?: "HEADLOCK_SENT"
        }
    }

    override fun clearHeadLevelConfig(): Result<String> {
        val status = probe()
        if (status !is HookStatus.Available) {
            return Result.failure(IllegalStateException(HookBridge.REASON_MISSING_MODULE))
        }
        return runCatching {
            val reply = context.contentResolver.call(
                HookBridge.PROVIDER_URI,
                HookBridge.CMD_CLEAR_HEADLOCK,
                null,
                null,
            )
            context.sendBroadcast(
                Intent(HookBridge.ACTION_HOOK_BROADCAST).apply {
                    putExtra("cmd", HookBridge.CMD_CLEAR_HEADLOCK)
                },
            )
            reply?.getString(HookBridge.EXTRA_MESSAGE) ?: "HEADLOCK_CLEARED"
        }
    }
}
