package yumi.music.app.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import yumi.music.app.design.liquidClickable
import yumi.music.app.design.yumiColors
import yumi.music.app.design.yumiPanel
import yumi.music.app.ui.components.Label
import yumi.music.app.ui.components.RoundIconButton

@Composable
internal fun ScanTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onClose: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = yumiColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(
            icon = Icons.Rounded.ArrowBack,
            contentDescription = "返回",
            modifier = Modifier
                .clip(CircleShape)
                .yumiPanel(22.dp, strength = 0.9f, solid = c.surface.copy(alpha = 0.6f)),
            tint = c.text,
            onClick = onBack,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Label(title)
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.textDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
        if (onClose != null) {
            Spacer(Modifier.width(8.dp))
            RoundIconButton(
                icon = Icons.Rounded.Close,
                contentDescription = "关闭",
                modifier = Modifier
                    .clip(CircleShape)
                    .yumiPanel(22.dp, strength = 0.9f, solid = c.surface.copy(alpha = 0.6f)),
                tint = c.text,
                onClick = onClose,
            )
        }
    }
}

@Composable
internal fun GlassKey(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    radius: Dp = 17.dp,
) {
    val c = yumiColors
    val source = remember { MutableInteractionSource() }
    val fill = if (accent) c.accent.copy(alpha = if (enabled) 0.92f else 0.35f) else Color.Transparent
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .yumiPanel(
                radius = radius,
                strength = if (accent) 1f else 0.82f,
                tint = if (accent) c.accent.copy(alpha = 0.7f) else Color.Transparent,
                solid = if (accent) fill else c.surface.copy(alpha = 0.52f),
            )
            .then(
                if (accent) {
                    Modifier.background(fill, RoundedCornerShape(radius))
                } else {
                    Modifier.border(1.dp, c.hairline.copy(alpha = 0.55f), RoundedCornerShape(radius))
                },
            )
            .liquidClickable(
                onClick = onClick,
                source = source,
                enabled = enabled,
                pressedScale = 0.94f,
                glow = if (accent) 0.16f else 0.08f,
                radius = radius,
            )
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 9.dp else 14.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accent) c.accentInk else c.text,
                    modifier = Modifier.size(if (compact) 19.dp else 22.dp),
                )
                if (text.isNotBlank()) Spacer(Modifier.height(3.dp))
            }
            if (text.isNotBlank()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (accent) c.accentInk else if (enabled) c.text else c.textFaint,
                    fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun CircleKey(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    size: Dp = 62.dp,
    enabled: Boolean = true,
    label: String? = null,
) {
    val c = yumiColors
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .yumiPanel(
                radius = size / 2,
                strength = 1f,
                tint = if (accent) c.accent.copy(alpha = 0.8f) else Color.Transparent,
                solid = if (accent) c.accent else c.surface.copy(alpha = 0.6f),
            )
            .then(
                if (accent) Modifier
                else Modifier.border(1.dp, c.hairline.copy(alpha = 0.6f), CircleShape),
            )
            .liquidClickable(
                onClick = onClick,
                source = source,
                enabled = enabled,
                pressedScale = 0.9f,
                glow = if (accent) 0.18f else 0.08f,
                radius = size / 2,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (accent) c.accentInk else c.text,
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (accent) c.accentInk else c.text,
                modifier = Modifier.size(size * 0.42f),
            )
        }
    }
}

@Composable
internal fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = yumiColors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .yumiPanel(18.dp, strength = 0.85f, solid = c.surface.copy(alpha = 0.58f))
            .border(1.dp, c.hairline.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.textFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = singleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onDone = { onImeAction?.invoke() },
                    onGo = { onImeAction?.invoke() },
                    onSearch = { onImeAction?.invoke() },
                    onSend = { onImeAction?.invoke() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
internal fun ScanSectionTitle(text: String, modifier: Modifier = Modifier) {
    val c = yumiColors
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = c.textFaint,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
internal fun ScanHint(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    val c = yumiColors
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) c.ember else c.textDim,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

@Composable
internal fun KeyRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 10.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

internal val KeyPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)

internal fun hostLabel(baseUrl: String): String = runCatching {
    val uri = android.net.Uri.parse(baseUrl)
    val host = uri.host.orEmpty()
    if (uri.port > 0) "$host:${uri.port}" else host
}.getOrDefault(baseUrl)