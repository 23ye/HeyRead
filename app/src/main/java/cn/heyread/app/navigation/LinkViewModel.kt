package cn.heyread.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import java.io.Serializable

internal data class PendingLink(val url: String, val internal: Boolean) : Serializable

internal class LinkViewModel(private val saved: SavedStateHandle) : ViewModel() {
  private val key = "heyread.pendingLink"
  val pending = saved.getStateFlow<PendingLink?>(key, null)

  fun accept(url: String?, internal: Boolean = false, fromHistory: Boolean = false) {
    if (fromHistory || url.isNullOrBlank() || url.length > 16384) return
    saved[key] = PendingLink(url, internal)
  }

  fun consume(request: PendingLink) {
    if (pending.value == request) saved[key] = null
  }
}
