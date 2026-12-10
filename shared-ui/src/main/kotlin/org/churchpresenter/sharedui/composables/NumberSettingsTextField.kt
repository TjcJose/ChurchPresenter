package org.churchpresenter.sharedui.composables

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import org.churchpresenter.theme.AppShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.churchpresenter.icons.generated.resources.Res as IconRes
import org.churchpresenter.icons.generated.resources.ic_add
import org.churchpresenter.icons.generated.resources.ic_remove
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.value_dialog_decrease
import org.churchpresenter.strings.generated.resources.value_dialog_increase
import org.churchpresenter.theme.elevationPalette
import org.churchpresenter.theme.sunken
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * A number the user steps rather than types at. It is the schedule's zoom pill: one sunken strip
 * holding a raised − and + (the same [ToolbarKey] the schedule uses) with the value between them,
 * so the whole thing reads as a single stepper and the keys stay put instead of waiting for the
 * pointer. The value box keeps whatever width it is given and the keys stay fixed, which is what
 * lets a two-digit value stay whole.
 *
 * A non-empty [label] is drawn as a small caption above the pill, as every other numeric setting in
 * the app has always had; the fields that need no caption (the Bible scroll delay/speed, the
 * schedule's zoom) leave it blank and get the bare pill.
 */
@Composable
fun NumberSettingsTextField(
    modifier: Modifier = Modifier.widthIn(min = 84.dp).width(IntrinsicSize.Max),
    label: String = "",
    initialText: Int = 8,
    range: IntRange,
    onValueChange: (Int) -> Unit,
) {
    var value by rememberSaveable(initialText) { mutableStateOf(initialText) }
    var isError by remember { mutableStateOf(false) }

    val step: (Int) -> Unit = { delta ->
        val newValue = value + delta
        if (newValue in range) {
            value = newValue
            onValueChange.invoke(newValue)
            isError = false
        } else {
            isError = true
        }
    }

    Column(modifier = modifier) {
        // The caption the caller asked for, drawn above the pill. The Bible scroll fields and the
        // schedule's zoom pill pass no label, so they keep the bare 28dp pill; every other numeric
        // setting in the app carries its caption here, exactly where it used to sit inside the box.
        if (label.isNotEmpty()) {
            Text(
                text = label.uppercase(),
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
        }
        Row(
            modifier = Modifier
                .height(28.dp)
                .sunken(
                    AppShape(10.dp),
                    elevationPalette(),
                    rim = if (isError) MaterialTheme.colorScheme.error else Color.Unspecified
                )
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarKey(
                painter = painterResource(IconRes.drawable.ic_remove),
                text = stringResource(Res.string.value_dialog_decrease),
                onClick = { step(-1) },
                style = ToolbarKeyStyle.RAISED,
                buttonSize = 24.dp,
                iconSize = 13.dp,
                tint = MaterialTheme.colorScheme.onSurface,
            )
            BasicTextField(
                interactionSource = remember { MutableInteractionSource() },
                maxLines = 1,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                singleLine = true,
                value = value.toString(),
                onValueChange = { newValue ->
                    val intValue = newValue.toIntOrNull() ?: 0
                    value = intValue
                    if (intValue in range) {
                        onValueChange.invoke(intValue)
                        isError = false
                    } else {
                        isError = true
                    }
                },
            )
            ToolbarKey(
                painter = painterResource(IconRes.drawable.ic_add),
                text = stringResource(Res.string.value_dialog_increase),
                onClick = { step(1) },
                style = ToolbarKeyStyle.RAISED,
                buttonSize = 24.dp,
                iconSize = 13.dp,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
