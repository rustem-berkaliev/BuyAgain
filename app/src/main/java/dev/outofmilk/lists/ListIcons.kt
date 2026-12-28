package dev.outofmilk.lists

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource

private val ListIcon.drawable: Int
    get() = when (this) {
        ListIcon.GENERAL -> R.drawable.list_general
        ListIcon.GROCERIES -> R.drawable.list_groceries
        ListIcon.PHARMACY -> R.drawable.list_pharmacy
        ListIcon.HOUSEHOLD -> R.drawable.list_household
        ListIcon.CLOTHING -> R.drawable.list_clothing
    }

val ListIcon.label: Int
    get() = when (this) {
        ListIcon.GENERAL -> R.string.icon_general
        ListIcon.GROCERIES -> R.string.icon_groceries
        ListIcon.PHARMACY -> R.string.icon_pharmacy
        ListIcon.HOUSEHOLD -> R.string.icon_household
        ListIcon.CLOTHING -> R.string.icon_clothing
    }

@Composable
fun ListGlyph(
    icon: ListIcon,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    description: String? = null
) {
    Icon(painterResource(icon.drawable), description, modifier, tint)
}
