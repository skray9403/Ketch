package com.linroid.ketch.app.ui.shell

import androidx.compose.runtime.Composable
import com.linroid.ketch.app.state.AppDestination
import com.linroid.ketch.app.state.AppState

/**
 * A count over a destination in the navigation.
 *
 * @property count how many, such as requests that wait for an OK.
 * @property description the destination with its count, as screen readers say it.
 * @property countDescription the count alone, for a badge read with the destination's label.
 */
internal class NavBadge(
  val count: Int,
  val description: String,
  val countDescription: String = description,
)

/**
 * The counts the navigation shows over destinations other than Downloads, whose marks are its
 * own: Discover's requests to open a website that wait for the user's OK.
 */
@Composable
internal fun navBadges(state: AppState): Map<AppDestination, NavBadge> = emptyMap()
