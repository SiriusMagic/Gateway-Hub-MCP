package com.zirakusa.gatewayhub.assistant

import android.net.Uri

/** What the last dataset action did, for the line under «Ampliar con IA» in RS. */
internal sealed interface DatasetNote {
    data class Added(val added: Int, val dropped: Int) : DatasetNote
    data class Imported(val added: Int, val dropped: Int) : DatasetNote
    /** [reason]: why DeepSeek or the file failed. */
    data class Failed(val reason: Reason) : DatasetNote
    enum class Reason { NO_KEY, KEY, BALANCE, BUSY, NETWORK, FORMAT, NOT_A_DATASET, STORAGE }
}

/** RS's handle on Lucía's dataset ([com.zirakusa.gatewayhub.assistant.local.DatasetStore]; a fake in screenshots). */
internal interface DatasetControls {
    val dataset: IntentDataset
    /** «Descargas/model/» when the file is kept in the shared folder; null while it is only inside Arka. */
    val where: String?
    /** The RS group being widened now («lucia» or an app id), or null. */
    val expanding: String?
    val note: DatasetNote?
    val hasKey: Boolean
    fun expand(group: String, asks: List<DatasetAsk>)
    fun import(uri: Uri)
    fun remove(phrase: DatasetPhrase)
    fun saveKey(key: String): Boolean
    fun forgetKey()
}

/** One intent to widen: its id, canonical phrase and what it does. */
internal data class DatasetAsk(val intent: String, val phrase: String, val what: String?)
