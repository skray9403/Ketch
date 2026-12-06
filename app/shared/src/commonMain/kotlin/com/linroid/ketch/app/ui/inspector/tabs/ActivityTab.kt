package com.linroid.ketch.app.ui.inspector.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.linroid.ketch.app.state.AppState
import com.linroid.ketch.app.state.TaskRow
import com.linroid.ketch.app.theme.KetchTheme
import ketch.app.shared.generated.resources.Res
import ketch.app.shared.generated.resources.inspector_activity_empty
import org.jetbrains.compose.resources.stringResource

@Composable
fun ActivityTab(state: AppState, row: TaskRow, modifier: Modifier = Modifier) {
  Column(modifier = modifier.fillMaxWidth()) {
    Text(
      text = stringResource(Res.string.inspector_activity_empty),
      style = KetchTheme.typography.caption,
      color = KetchTheme.colors.textTertiary,
    )
  }
}
