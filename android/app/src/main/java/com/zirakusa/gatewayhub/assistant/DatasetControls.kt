package com.zirakusa.gatewayhub.assistant

import android.net.Uri

/** What the last dataset action did, for the line under «Ampliar con IA» in RS. */
internal sealed interface DatasetNote {
    /** [local]: the local model that wrote them when DeepSeek could not, and [notice] why. */
    data class Added(val added: Int, val dropped: Int, val local: String? = null, val notice: Reason? = null) : DatasetNote
    data class Imported(val added: Int, val dropped: Int) : DatasetNote
    /** [reason]: why DeepSeek or the file failed; [noLocal]: DeepSeek failed and there is no local model to use instead. */
    data class Failed(val reason: Reason, val noLocal: Boolean = false) : DatasetNote
    enum class Reason { NO_KEY, KEY, BALANCE, BUSY, NETWORK, FORMAT, NOT_A_DATASET, STORAGE }
}

/** RS's handle on Lucía's dataset ([com.zirakusa.gatewayhub.assistant.local.DatasetStore]; a fake in screenshots). */
internal interface DatasetControls {
    val dataset: IntentDataset
    /** «Descargas/model/» when the file is kept in the shared folder; null while it is only inside Arka. */
    val where: String?
    /** The RS group being widened now (a category), [ALL] for «Ampliar todas las categorías», or null. */
    val expanding: String?
    val note: DatasetNote?
    val hasKey: Boolean
    fun expand(group: String, asks: List<DatasetAsk>)
    /** «Ampliar todas las categorías»: every group in turn, one note at the end. */
    fun expandAll(groups: List<Pair<String, List<DatasetAsk>>>)
    fun import(uri: Uri)
    fun remove(phrase: DatasetPhrase)
    fun saveKey(key: String): Boolean
    fun forgetKey()
}

/** [DatasetControls.expanding] while every category is being widened. */
internal const val ALL = "*"

/** One intent to widen: its id, canonical phrase and what it does. */
internal data class DatasetAsk(val intent: String, val phrase: String, val what: String?)
