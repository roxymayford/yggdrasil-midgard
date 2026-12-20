package com.roxymayford.roxterm.midgard.kernel

import kotlinx.serialization.json.Json

/**
 * Kontrak pesan IPC `Messenger` dan serializer JSON antara proses UI dan `:midgard_kernel`.
 */
object KernelProtocol {
    const val MSG_PROBE = 1
    const val MSG_PROBE_RESULT = 2
    const val MSG_SHUTDOWN = 3
    const val MSG_INIT = 4
    const val MSG_EXECUTE = 5
    const val MSG_INTERRUPT = 6
    const val MSG_RESET = 7
    const val MSG_APP_STATE = 8
    const val MSG_ASSIST = 9

    const val MSG_STREAM = 10
    const val MSG_DISPLAY = 11
    const val MSG_RESULT = 12
    const val MSG_ERROR = 13
    const val MSG_STATUS = 14
    const val MSG_RESET_RESULT = 15
    const val MSG_IDLE_SHUTDOWN = 16
    const val MSG_ASSIST_RESULT = 17

    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_ERROR = "error"
    const val KEY_CELL_ID = "cell_id"
    const val KEY_CODE = "code"
    const val KEY_PLOT_DIR = "plot_dir"
    const val KEY_DATA_DIR = "data_dir"
    const val KEY_MPL_CONFIG_DIR = "mpl_config_dir"
    const val KEY_STREAM_NAME = "stream_name"
    const val KEY_TEXT = "text"
    const val KEY_STATUS = "status"
    const val KEY_MESSAGE = "message"
    const val KEY_OK = "ok"
    const val KEY_IS_BACKGROUND = "is_background"
    const val KEY_CURSOR = "cursor"
    const val KEY_REQUEST_ID = "request_id"

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Mengubah [MidgardRuntimeProbe] menjadi JSON stabil untuk transportasi IPC/pengujian.
     */
    fun encodeProbePayload(probe: MidgardRuntimeProbe): String {
        return jsonCodec.encodeToString(MidgardRuntimeProbe.serializer(), probe)
    }

    /**
     * Menguraikan JSON hasil probe dari Python; mengembalikan `null` jika JSON kosong atau rusak.
     */
    fun decodeProbePayload(rawJson: String?): MidgardRuntimeProbe? {
        if (rawJson.isNullOrBlank()) {
            return null
        }
        return runCatching {
            jsonCodec.decodeFromString(MidgardRuntimeProbe.serializer(), rawJson)
        }.getOrNull()
    }

    fun encodeRichPayload(payload: KernelRichPayload): String {
        return jsonCodec.encodeToString(KernelRichPayload.serializer(), payload)
    }

    fun decodeRichPayload(rawJson: String?): KernelRichPayload? {
        if (rawJson.isNullOrBlank()) {
            return null
        }
        return runCatching {
            jsonCodec.decodeFromString(KernelRichPayload.serializer(), rawJson)
        }.getOrNull()
    }

    fun encodeExecuteResponse(response: KernelExecuteResponse): String {
        return jsonCodec.encodeToString(KernelExecuteResponse.serializer(), response)
    }

    fun decodeExecuteResponse(rawJson: String?): KernelExecuteResponse? {
        if (rawJson.isNullOrBlank()) {
            return null
        }
        return runCatching {
            jsonCodec.decodeFromString(KernelExecuteResponse.serializer(), rawJson)
        }.getOrNull()
    }

    fun encodeAssistResponse(response: KernelAssistResponse): String {
        return jsonCodec.encodeToString(KernelAssistResponse.serializer(), response)
    }

    fun decodeAssistResponse(rawJson: String?): KernelAssistResponse? {
        if (rawJson.isNullOrBlank()) {
            return null
        }
        return runCatching {
            jsonCodec.decodeFromString(KernelAssistResponse.serializer(), rawJson)
        }.getOrNull()
    }
}
