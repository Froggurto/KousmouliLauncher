package com.workspacehub.launcher

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/** What pages remember while you are on another one, such as how far they were scrolled. Null where nothing is kept. */
val LocalKept = staticCompositionLocalOf<HashMap<String, Any>?> { null }

/** How far a page is scrolled. It is still there when you come back to the page with this [name]. Null forgets it. */
@Composable
fun keptScroll(name: String?): ScrollState {
    val all = LocalKept.current
    return if (all == null || name == null) rememberScrollState() else remember(all, name) { all.getOrPut("scroll $name") { ScrollState(0) } as ScrollState }
}

/** Something else about a page that is still the same when you come back to it. */
@Suppress("UNCHECKED_CAST")
@Composable
fun <T> kept(name: String, usual: T): MutableState<T> {
    val all = LocalKept.current
    return remember(all, name) { if (all == null) mutableStateOf(usual) else all.getOrPut("value $name") { mutableStateOf(usual) } as MutableState<T> }
}
