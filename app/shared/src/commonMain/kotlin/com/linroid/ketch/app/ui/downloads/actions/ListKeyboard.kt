package com.linroid.ketch.app.ui.downloads.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import com.linroid.ketch.app.state.TaskRow

@Stable
class ListKeyboard internal constructor(
  private val selection: ListSelection,
) {
  val focusRequester: FocusRequester = FocusRequester()
  var hasFocus: Boolean by mutableStateOf(false)
  var focusVisible: Boolean by mutableStateOf(false)

  fun focus() {
    runCatching { focusRequester.requestFocus() }
  }

  fun handle(event: KeyEvent, rows: List<TaskRow>, pageSize: Int): Boolean = false
}

@Composable
internal fun rememberListKeyboard(
  selection: ListSelection,
  runner: RowActionRunner,
  menu: RowMenuState,
): ListKeyboard = remember(selection) { ListKeyboard(selection) }

internal fun Modifier.listKeys(
  keyboard: ListKeyboard,
  rows: () -> List<TaskRow>,
  pageSize: () -> Int,
): Modifier = this
  .focusRequester(keyboard.focusRequester)
  .onFocusChanged { keyboard.hasFocus = it.hasFocus }
  .onKeyEvent { keyboard.handle(it, rows(), pageSize()) }
