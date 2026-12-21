package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ComposerImageAttachment
import com.example.ui.i18n.AppStrings
import com.example.ui.theme.LocalReaderColors
import com.example.ui.viewmodel.ChatModeDraftState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ChatComposer(
    strings: AppStrings,
    state: ChatModeDraftState,
    isSending: Boolean,
    onTextChange: (String) -> Unit,
    onPickImages: () -> Unit,
    onRemoveImage: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onOpenApiSettings: () -> Unit,
    onDismissError: () -> Unit
) {
    val colors = LocalReaderColors.current
    Surface(
        color = colors.bgTopbar,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            HorizontalDivider(color = colors.borderMain, thickness = 1.dp)

            AnimatedVisibility(visible = state.errorBanner.isNotBlank()) {
                Surface(
                    color = colors.dangerBg,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.errorBanner,
                            color = colors.textBright,
                            fontSize = 11.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.errorBanner.contains("API key", ignoreCase = true) || state.errorBanner.contains("403")) {
                            TextButton(onClick = onOpenApiSettings) {
                                Text(strings.cmOpenSettings, color = colors.textLink, fontSize = 11.sp)
                            }
                        }
                        IconButton(onClick = onDismissError) {
                            Icon(Icons.Outlined.Close, contentDescription = strings.close, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Lightweight thumbnail strip for selected images (zero-permission Photo Picker)
            if (state.attachedImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.attachedImages.forEach { img ->
                        ImageThumbChip(img = img, onRemove = { onRemoveImage(img.id) })
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = onPickImages,
                    enabled = !isSending,
                    modifier = Modifier.testTag("composer_attach_images_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddPhotoAlternate,
                        contentDescription = strings.cmAttachImages,
                        tint = colors.textSecondary
                    )
                }

                OutlinedTextField(
                    value = state.composerText,
                    onValueChange = onTextChange,
                    placeholder = { Text(strings.cmPlaceholder, fontSize = 13.sp, color = colors.textDim) },
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.bgInput,
                        unfocusedContainerColor = colors.bgInput,
                        focusedBorderColor = colors.borderStrong,
                        unfocusedBorderColor = colors.borderMain,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("composer_text_input")
                )

                Spacer(Modifier.width(6.dp))

                Surface(
                    onClick = if (isSending) onStop else onSend,
                    color = if (isSending) colors.danger else colors.textBright,
                    shape = CircleShape,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(if (isSending) "composer_stop_button" else "composer_send_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSending) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                            contentDescription = if (isSending) strings.cmStop else strings.cmSend,
                            tint = if (isSending) Color.White else colors.bgApp,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageThumbChip(
    img: ComposerImageAttachment,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalReaderColors.current
    var bmp by remember(img.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(img.uri) {
        bmp = withContext(Dispatchers.IO) {
            try {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(img.uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                val sample = maxOf(1, minOf(opts.outWidth, opts.outHeight) / 120)
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(img.uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    Box(modifier = Modifier.size(64.dp)) {
        Surface(
            color = colors.bgSurfaceHigh,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, colors.borderStrong),
            modifier = Modifier.size(64.dp)
        ) {
            val b = bmp
            if (b != null) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = img.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text("IMG", color = colors.textDim, fontSize = 10.sp)
                }
            }
        }
        Surface(
            onClick = onRemove,
            color = Color(0xCC000000),
            shape = CircleShape,
            modifier = Modifier
                .size(22.dp)
                .align(Alignment.TopEnd)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, contentDescription = "Remove image", tint = Color.White, modifier = Modifier.size(13.dp))
            }
        }
    }
}
