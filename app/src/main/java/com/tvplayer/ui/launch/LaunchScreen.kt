package com.tvplayer.ui.launch

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvplayer.R
import com.tvplayer.model.ResolveState
import com.tvplayer.remote.QrCodeGenerator

private const val DEFAULT_TEST_EPISODE_URL = "https://www.dizibox.live/dexter-resurrection-2-sezon-8-bolum-izle/"

@Composable
fun LaunchScreen(
    initialUrl: String,
    resolveState: ResolveState,
    onPlayUrl: (String) -> Unit,
    onClearError: () -> Unit,
    remoteControlUrl: String?
) {
    var urlText by remember(initialUrl) {
        mutableStateOf(initialUrl.ifBlank { DEFAULT_TEST_EPISODE_URL })
    }
    var isEditingUrl by remember { mutableStateOf(false) }

    val playButtonFocus = remember { FocusRequester() }
    val surfaceFocus = remember { FocusRequester() }
    val textFieldFocus = remember { FocusRequester() }
    val isResolving = resolveState is ResolveState.Resolving
    val qrBitmap = remember(remoteControlUrl) { remoteControlUrl?.let { QrCodeGenerator.generate(it, 220) } }

    LaunchedEffect(Unit) {
        playButtonFocus.requestFocus()
    }

    LaunchedEffect(isEditingUrl) {
        if (isEditingUrl) textFieldFocus.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0E14))
            .imePadding()
            .padding(horizontal = 56.dp, vertical = 40.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.78f),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = "TV Native HLS Player",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "Sıfır WebView • Saf Kotlin Çözümleme • Donanım Hızlandırmalı Media3 Oynatıcı",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                onClick = { isEditingUrl = true },
                enabled = !isResolving,
                shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0xFF141923),
                    focusedContainerColor = Color(0xFF1A2230)
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, Color(0xFF2B3547))),
                    focusedBorder = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary))
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(surfaceFocus)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    BasicTextField(
                        value = urlText,
                        onValueChange = {
                            urlText = it
                            if (resolveState is ResolveState.Error) onClearError()
                        },
                        enabled = !isResolving,
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFFF1F5F9), fontSize = 16.sp),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                isEditingUrl = false
                                surfaceFocus.requestFocus()
                                if (urlText.isNotBlank() && !isResolving) onPlayUrl(urlText)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(textFieldFocus)
                            .focusProperties { canFocus = isEditingUrl }
                            .onPreviewKeyEvent { keyEvent ->
                                if (isEditingUrl &&
                                    keyEvent.type == KeyEventType.KeyDown &&
                                    (keyEvent.key == Key.Back || keyEvent.key == Key.Escape)
                                ) {
                                    isEditingUrl = false
                                    surfaceFocus.requestFocus()
                                    true
                                } else {
                                    false
                                }
                            }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        isEditingUrl = false
                        if (urlText.isNotBlank()) onPlayUrl(urlText)
                    },
                    enabled = !isResolving && urlText.isNotBlank(),
                    modifier = Modifier.focusRequester(playButtonFocus)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isResolving) "Çözümleniyor…" else "Çözümle ve Oynat")
                }

                OutlinedButton(
                    onClick = {
                        isEditingUrl = false
                        urlText = DEFAULT_TEST_EPISODE_URL
                        onClearError()
                    },
                    enabled = !isResolving
                ) {
                    Text("Varsayılan Test URL")
                }
            }

            Spacer(Modifier.height(4.dp))

            when (resolveState) {
                is ResolveState.Resolving -> Text(
                    text = resolveState.step,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                is ResolveState.Error -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF2B1418), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = resolveState.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = resolveState.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFCA5A5)
                    )
                }

                else -> Unit
            }

            if (qrBitmap != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        bitmap = qrBitmap,
                        contentDescription = "Phone link and remote control QR code",
                        modifier = Modifier.size(112.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Scan with your phone to send a link or open the web remote")
                        Text(
                            remoteControlUrl?.substringBefore('?').orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
