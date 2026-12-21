package cn.heyread.app.navigation

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkViewModelTest {
  @Test fun restoresPendingRequestOnceAndIgnoresHistory() {
    val state = SavedStateHandle()
    val url = "heybox://link?link_id=123"
    LinkViewModel(state).accept(url, internal = true)
    val restored = LinkViewModel(SavedStateHandle(state.keys().associateWith { state.get<Any>(it) }))
    val request = PendingLink(url, internal = true)
    assertEquals(request, restored.pending.value)
    restored.consume(request)
    restored.accept(url, fromHistory = true)
    assertNull(restored.pending.value)
  }

  @Test fun lateCompletionCannotClearNewRequest() {
    val vm = LinkViewModel(SavedStateHandle())
    vm.accept("heybox://link?link_id=123")
    val first = requireNotNull(vm.pending.value)
    vm.accept("heybox://link?link_id=456")
    vm.consume(first)
    assertEquals(PendingLink("heybox://link?link_id=456", false), vm.pending.value)
  }
}
