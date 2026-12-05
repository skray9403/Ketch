package com.linroid.ketch.app.ui.shell

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.linroid.ketch.app.i18n.resolve
import com.linroid.ketch.app.icons.KetchIcon
import com.linroid.ketch.app.icons.KetchIconImage
import com.linroid.ketch.app.input.KetchCommands
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.action_add
import org.jetbrains.compose.resources.stringResource

/**
 * Off-the-shelf Material 3 Expressive ExtendedFloatingActionButton at the bottom end.
 * Shrinks to a squircle FAB when the list scrolls down; long-press adds the clipboard link at once.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AddFab(
  expanded: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = KetchTheme.colors
  val label = stringResource(Res.string.action_add)
  val interactions = remember { MutableInteractionSource() }
  Box(
    modifier = modifier.combinedClickable(
      interactionSource = interactions,
      indication = null,
      role = Role.Button,
      onClickLabel = KetchCommands.Add.label.resolve(),
      onLongClickLabel = KetchCommands.AddClipboardLink.label.resolve(),
      onLongClick = onLongClick,
      onClick = onClick,
    ),
  ) {
    ExtendedFloatingActionButton(
      expanded = expanded,
      onClick = onClick,
      shape = KetchTheme.shapes.full,
      containerColor = colors.accent,
      contentColor = colors.onAccent,
      interactionSource = interactions,
      icon = {
        KetchIconImage(KetchIcon.Plus, size = GlyphLarge, tint = colors.onAccent)
      },
      text = {
        Text(text = label, style = KetchTheme.typography.label, color = colors.onAccent)
      },
    )
  }
}

/** Runs [onPress] when the secondary button goes down here, as a right click does. */
internal fun Modifier.onSecondaryPress(onPress: () -> Unit): Modifier = composed {
  val current by rememberUpdatedState(onPress)
  pointerInput(Unit) {
    awaitPointerEventScope {
      while (true) {
        val event = awaitPointerEvent()
        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
          event.changes.forEach { it.consume() }
          current()
        }
      }
    }
  }
}

private val GlyphLarge = 24.dp
