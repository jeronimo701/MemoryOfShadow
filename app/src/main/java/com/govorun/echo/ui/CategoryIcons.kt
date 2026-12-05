
package com.govorun.echo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.adamglin.phosphoricons.regular.MusicNote
import com.adamglin.phosphoricons.regular.FirstAid
import com.adamglin.phosphoricons.regular.Airplane
import com.adamglin.phosphoricons.regular.Lightbulb
import com.adamglin.phosphoricons.regular.Clock
import com.adamglin.phosphoricons.regular.MapPin
import com.adamglin.phosphoricons.regular.PawPrint
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.Tag
import com.adamglin.phosphoricons.regular.House
import com.adamglin.phosphoricons.regular.Briefcase
import com.adamglin.phosphoricons.regular.ShoppingCart
import com.adamglin.phosphoricons.regular.FilmSlate
import com.adamglin.phosphoricons.regular.Code
import com.adamglin.phosphoricons.regular.BookOpen
import com.adamglin.phosphoricons.regular.Heart
import com.govorun.echo.R

private data class CategoryIcon(val id: String, val label: Int, val vector: ImageVector? = null, val art: Int? = null)
private fun icons() = with(PhosphorIcons.Regular) {
    listOf(CategoryIcon("tag", R.string.category_icon_tag, Tag), CategoryIcon("home", R.string.category_icon_home, House),
        CategoryIcon("work", R.string.category_icon_work, Briefcase), CategoryIcon("shopping", R.string.category_icon_shop, ShoppingCart),
        CategoryIcon("film", R.string.category_icon_film, FilmSlate), CategoryIcon("code", R.string.category_icon_code, Code),
        CategoryIcon("book", R.string.category_icon_book, BookOpen), CategoryIcon("heart", R.string.category_icon_heart, Heart),
        CategoryIcon("music", R.string.category_icon_music, MusicNote), CategoryIcon("health", R.string.category_icon_health, FirstAid),
        CategoryIcon("travel", R.string.category_icon_travel, Airplane), CategoryIcon("idea", R.string.category_icon_idea, Lightbulb),
        CategoryIcon("clock", R.string.category_icon_clock, Clock),
        CategoryIcon("pin", R.string.category_icon_pin, MapPin), CategoryIcon("pet", R.string.category_icon_pet, PawPrint),
        CategoryIcon("ai", R.string.category_icon_ai, art = R.drawable.category_ai),
        CategoryIcon("eva", R.string.category_icon_eva, art = R.drawable.category_eva),
        CategoryIcon("fairy", R.string.category_icon_fairy, art = R.drawable.category_fairy),
        CategoryIcon("frost", R.string.category_icon_frost, art = R.drawable.category_frost),
        CategoryIcon("amber", R.string.category_icon_amber, art = R.drawable.category_amber),
        CategoryIcon("jade", R.string.category_icon_jade, art = R.drawable.category_jade))
}
private val categoryIcons = icons().associateBy { it.id }
private data class CategoryPreset(val name: String, val icon: String, val color: Int? = null)
private val categoryPresets = listOf(
    CategoryPreset("Дом", "home", 2),
    CategoryPreset("Работа", "work", 4),
    CategoryPreset("Покупки", "shopping", 0),
    CategoryPreset("Фильмы", "film", 5),
    CategoryPreset("Музыка", "music", 6),
    CategoryPreset("Книги", "book", 1),
    CategoryPreset("На будущее", "idea", 3),
    CategoryPreset("Когда-нибудь потом", "clock", 7),
    CategoryPreset("ИИ", "ai"), CategoryPreset("Ева", "eva"), CategoryPreset("Феечка", "fairy"),
)
private fun categoryPreset(name: String): CategoryPreset? =
    categoryPresets.firstOrNull { sameTag(listOf(it.name), name) != null }
internal fun presetCategoryIcon(name: String): String? = categoryPreset(name)?.icon
internal fun presetCategoryColor(name: String): Int? = categoryPreset(name)?.color

@Composable
internal fun CategoryGlyph(id: String?, modifier: Modifier, tint: Color) {
    val option = categoryIcons[id]
    val art = option?.art
    if (art != null) Icon(painterResource(art), null, modifier, tint = Color.Unspecified)
    else Icon(option?.vector ?: PhosphorIcons.Regular.Tag, null, modifier, tint)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPresets(existing: List<String>, onPick: (String) -> Unit) {
    val offered = categoryPresets.filter { (name, _) -> sameTag(existing, name) == null }
    if (offered.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.category_presets), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            offered.forEach { (name, icon) ->
                AssistChip(onClick = { onPick(name) }, label = { Text(name) },
                    leadingIcon = { CategoryGlyph(icon, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurface) })
            }
        }
    }
}

/** Adjust brightness just enough that the selected hue stays readable on the existing card theme. */
internal fun readableCategoryColor(color: Color, background: Color, ink: Color): Color {
    val light = background.luminance()
    fun contrast(other: Color): Float {
        val value = other.luminance()
        return (maxOf(light, value) + .05f) / (minOf(light, value) + .05f)
    }
    if (contrast(color) >= 4.5f) return color
    var low = 0f
    var high = 1f
    repeat(8) { val at = (low + high) / 2f; if (contrast(lerp(color, ink, at)) >= 4.5f) high = at else low = at }
    return lerp(color, ink, high)
}

@Composable
internal fun CategoryIconDialog(id: String?, onDismiss: () -> Unit, onIcon: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_category_icon)) },
        text = {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = ((maxWidth.value + 6f) / 54f).toInt().coerceIn(2, 5)
                Column(Modifier.heightIn(max = 310.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (choices in categoryIcons.values.chunked(columns)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (choice in choices) {
                                val selected = (id ?: "tag") == choice.id
                                val label = stringResource(choice.label)
                                val shape = RoundedCornerShape(12.dp)
                                Surface(
                                    Modifier.weight(1f).aspectRatio(1f).clip(shape).semantics { contentDescription = label }
                                        .selectable(selected, role = Role.RadioButton) { onIcon(choice.id) },
                                    shape = shape,
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        CategoryGlyph(choice.id, Modifier.size(if (choice.art == null) 23.dp else 32.dp), MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                            repeat(columns - choices.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

