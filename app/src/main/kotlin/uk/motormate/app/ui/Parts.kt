package uk.motormate.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.motormate.app.R
import uk.motormate.app.domain.ShownMiles
import uk.motormate.core.Status
import uk.motormate.core.grouped
import java.io.File

/** Smallest height for anything you press, sized for cold or greasy fingers. */
val TOUCH = 56.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
    bottom: @Composable () -> Unit = {},
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() }) },
                navigationIcon = { if (onBack != null) IconButton(onBack, Modifier.size(TOUCH)) { Icon(painterResource(R.drawable.ic_back), "Back") } },
                actions = { actions() },
            )
        },
        bottomBar = bottom,
    ) { inner ->
        // What the bars already cover is used up here, so the keyboard only pushes by the rest.
        val base = Modifier.padding(inner).consumeWindowInsets(inner).imePadding().fillMaxWidth()
        Column(
            (if (scroll) base.verticalScroll(rememberScrollState()) else base).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            content()
            if (scroll) Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
fun Faded(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) =
    Text(text, modifier, color = LocalPalette.current.faded, style = style)

@Composable
fun Rule() = HorizontalDivider(color = LocalPalette.current.rule)

/** The mileage as a mechanical counter. Estimates look different and say so. */
@Composable
fun OdometerDrum(miles: ShownMiles) {
    val p = LocalPalette.current
    val digits = miles.miles.toString().padStart(6, '0')
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "${if (miles.estimated) "Estimated mileage" else "Mileage"}: ${miles.miles.grouped()}" }
            .background(p.drum, RoundedCornerShape(6.dp)).border(1.dp, p.rule, RoundedCornerShape(6.dp)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        digits.forEachIndexed { i, c ->
            val units = i == digits.lastIndex
            val leading = i < digits.length - miles.miles.toString().length
            Box(
                Modifier.background(if (units) p.drumInk else Color(0xFF1B2023), RoundedCornerShape(3.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                val ink = if (units) p.drum else p.drumInk
                Text(c.toString(), style = MaterialTheme.typography.displaySmall, color = ink.copy(alpha = if (leading) .35f else if (miles.estimated) .72f else 1f))
            }
        }
    }
}

/** Wording that can never let an estimate pass for a reading. */
fun ShownMiles.text(): String = when {
    !estimated -> "${miles.grouped()} miles"
    atMost -> "at most ${miles.grouped()} miles"
    atLeast -> "at least ${miles.grouped()} miles"
    else -> "about ${miles.grouped()} miles (estimated)"
}

@Composable
fun StatusMark(status: Status, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            painterResource(
                when (status) {
                    Status.STOP -> R.drawable.ic_stop
                    Status.ATTENTION -> R.drawable.ic_attention
                    Status.OK -> R.drawable.ic_ok
                    Status.UNKNOWN -> R.drawable.ic_unknown
                },
            ),
            null, Modifier.size(18.dp), tint = p.of(status),
        )
        Text(status.label, style = MaterialTheme.typography.labelMedium, color = p.of(status))
    }
}

@Composable
fun Warning(text: String, danger: Boolean = false, content: @Composable ColumnScope.() -> Unit = {}) {
    val p = LocalPalette.current
    val tone = if (danger) p.stop else p.needle
    Column(
        Modifier.fillMaxWidth().border(BorderStroke(1.5.dp, tone), RoundedCornerShape(8.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(if (danger) R.drawable.ic_stop else R.drawable.ic_attention), null, Modifier.size(22.dp), tint = tone)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
        content()
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 60.dp), enabled, shape = RoundedCornerShape(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
    }

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    OutlinedButton(onClick, modifier.heightIn(min = TOUCH), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, if (danger) p.stop else p.rule)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (danger) p.stop else p.ink)
    }
}

@Composable
fun Input(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    options: KeyboardOptions? = null,
    suffix: String? = null,
    lines: Int = 1,
    big: Boolean = false,
) {
    val size = if (big) TextStyle(fontFamily = Condensed, fontWeight = FontWeight.SemiBold, fontSize = 34.sp) else MaterialTheme.typography.bodyLarge
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(),
        label = { Text(label) }, textStyle = size,
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        keyboardOptions = options ?: KeyboardOptions(keyboardType = keyboard),
        suffix = suffix?.let { { Text(it) } },
        singleLine = lines == 1, minLines = lines, shape = RoundedCornerShape(8.dp),
    )
}

/** One choice from a few, all visible at once so it takes a single tap. */
@Composable
fun <T> Choice(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val p = LocalPalette.current
    FlowRow(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(if (on) p.needle else p.panel)
                    .border(1.dp, if (on) p.needle else p.rule, RoundedCornerShape(8.dp))
                    .selectable(on, role = Role.RadioButton) { onPick(o) }.padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), style = MaterialTheme.typography.labelLarge, color = if (on) p.onNeedle else p.ink) }
        }
    }
}

@Composable
fun Toggle(text: String, on: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TOUCH).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Faded(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, null)
    }
}

/** A line in a list that opens something. */
@Composable
fun LineItem(title: String, detail: String? = null, onClick: (() -> Unit)? = null, leading: @Composable (() -> Unit)? = null, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = TOUCH).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!detail.isNullOrBlank()) Faded(detail)
        }
        if (trailing != null) Text(trailing, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun Photo(file: File, description: String, modifier: Modifier = Modifier, maxSide: Int = 600) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
    }
    val b = bitmap
    if (b == null) Box(modifier.background(LocalPalette.current.raised), contentAlignment = Alignment.Center) { Faded(if (file.exists()) "" else "Photo missing") }
    else Image(b, description, modifier, contentScale = if (maxSide > 600) ContentScale.Fit else ContentScale.Crop)
}
