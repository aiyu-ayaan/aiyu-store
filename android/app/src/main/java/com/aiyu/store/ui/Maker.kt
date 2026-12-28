package com.aiyu.store.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aiyu.store.R

/** Opens the sheet. */
@Composable
fun MakerRow(onOpen: () -> Unit) {
    Surface(onOpen, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(20.dp, 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ayaan), null, Modifier.size(56.dp).clip(MaterialShapes.Cookie9Sided.toShape()))
            Text(stringResource(R.string.maker), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        }
    }
}

/** Who makes the apps. The same texts are in the web client. */
@Composable
fun MakerSheet(onClose: () -> Unit) {
    val open = LocalUriHandler.current
    val links = listOf(
        stringResource(R.string.maker_portfolio) to "https://me.aiyu.co.in/",
        "GitHub" to "https://github.com/aiyu-ayaan",
        "LinkedIn" to "https://www.linkedin.com/in/aiyu",
        "Instagram" to "https://instagram.com/aiyu.dev_",
        stringResource(R.string.maker_write) to "https://me.aiyu.co.in/contact-us",
    )
    ModalBottomSheet(onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp, 8.dp, 24.dp, 32.dp), Arrangement.spacedBy(14.dp)) {
            Image(painterResource(R.drawable.ayaan), null, Modifier.size(104.dp).clip(MaterialShapes.Cookie9Sided.toShape()))
            Text(stringResource(R.string.maker_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.maker_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                links.forEach { (name, address) -> FilledTonalButton({ open.openUri(address) }, shapes = ButtonDefaults.shapes()) { Text(name) } }
            }
        }
    }
}
