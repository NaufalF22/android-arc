package app.aarc

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A Material Symbols icon (Outlined, weight 400) from res/drawable, tinted with the current content colour.
 * Add more with: python3 tools/fetch_symbols.py <name> ...   (names from https://fonts.google.com/icons)
 */
@Composable
fun Sym(id: Int, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(size))
}
