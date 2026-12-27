// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LaptopWindows
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun kindIcon(k: DeviceKind): ImageVector = when (k) {
    DeviceKind.FireTv -> Icons.Rounded.Tv
    DeviceKind.FireSystem -> Icons.Rounded.LaptopWindows
    else -> Icons.Rounded.Devices
}

/** Switches the remote to [d] and connects. */
fun useDevice(c: android.content.Context, d: Device) {
    Devices.select(c, d)
    TvLink.cachedApps = null
    MainActivity.connect(c)
}

/**
 * Saved devices (tap to switch), Search for new ones on this network, add by address.
 * Searching first on an empty list, so a new phone finds its TV in one step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by Devices.list.collectAsStateWithLifecycle()
    val currentId by Devices.currentId.collectAsStateWithLifecycle()
    val link by TvLink.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Scanner.Found>>(emptyList()) }
    var moved by remember { mutableStateOf<List<Device>>(emptyList()) }
    var manual by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Device?>(null) }

    fun search() {
        if (searching) return
        searching = true
        found = emptyList()
        moved = emptyList()
        scope.launch {
            try {
                Scanner.search(ctx) { f ->
                    val old = f.moved
                    if (old == null) {
                        found = (found + f).sortedWith(Scanner.ORDER)
                    } else if (moved.none { it.id == old.id }) {   // a TV with two new addresses answers twice
                        // A saved device with a new address: take it over, and connect if it's the chosen one.
                        Devices.moved(ctx, old.id, f.host, f.port)?.let { d ->
                            moved = moved + d
                            if (d.id == Devices.currentId.value) useDevice(ctx, d)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Shows what was found until then.
            }
            searching = false
            searched = true
        }
    }
    LaunchedEffect(Unit) { if (saved.isEmpty()) search() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.Menu,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.devices_title), color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { manual = true }) {
                    Icon(Icons.Rounded.Add, null, tint = C.SubText, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.devices_add_address), color = C.SubText)
                }
            }
            val news = found.filter { f -> !Saved(saved, currentId).knows(f.host, f.port, f.ident?.serial.orEmpty()) }
            LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (saved.isEmpty()) {
                    item { Hint(stringResource(R.string.devices_none_saved)) }
                }
                items(saved, key = { it.id }) { d ->
                    val current = d.id == currentId
                    val online = current && link.phase == TvLink.Phase.Online
                    SavedRow(
                        d, current, online,
                        onClick = { useDevice(ctx, d); onDismiss() },
                        onRename = { renaming = d },
                        onRemove = {
                            if (current) TvLink.stop(byUser = false)
                            Devices.remove(ctx, d.id)
                            if (current) Devices.current()?.let { useDevice(ctx, it) }
                        },
                    )
                }
                item {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.devices_found), color = C.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        if (searching) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = C.Accent)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.devices_searching), color = C.SubText, fontSize = 13.sp)
                        } else {
                            TextButton(onClick = { search() }) {
                                Icon(Icons.Rounded.Search, null, tint = C.Accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.devices_search), color = C.Accent)
                            }
                        }
                    }
                }
                items(moved, key = { "moved " + it.id }) { d -> Hint(stringResource(R.string.devices_moved, d.name, d.address)) }
                if (searched && !searching && news.isEmpty() && moved.isEmpty()) {
                    item { Hint(stringResource(if (found.isEmpty()) R.string.devices_nothing else R.string.devices_all_saved)) }
                }
                items(news, key = { "${it.host}:${it.port}" }) { f ->
                    FoundRow(f) {
                        val d = Devices.add(ctx, f.host, f.port, f.ident)
                        useDevice(ctx, d)
                        if (!f.allowed) Toast.makeText(ctx, R.string.devices_allow_now, Toast.LENGTH_LONG).show()
                        onDismiss()
                    }
                }
            }
        }
    }

    if (manual) {
        AddDeviceDialog(onDismiss = { manual = false }) { host, port ->
            val d = Devices.add(ctx, host, port, null)
            useDevice(ctx, d)
            manual = false
            onDismiss()
        }
    }
    renaming?.let { d ->
        RenameDialog(d, onDismiss = { renaming = null }) { Devices.rename(ctx, d.id, it); renaming = null }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = C.SubText, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp))
}

@Composable
private fun SavedRow(d: Device, current: Boolean, online: Boolean, onClick: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (current) C.Surface else C.Menu)
            .clickable(onClick = onClick).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(kindIcon(d.kind), null, tint = if (current) C.Accent else C.SubText)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, color = C.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (online) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(7.dp).background(C.Green, CircleShape))
                }
            }
            Text(
                listOf(d.address, d.model).filter { it.isNotBlank() }.joinToString(" · "),
                color = C.SubText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.menu_more), tint = C.SubText) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.devices_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(stringResource(R.string.devices_remove)) }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun FoundRow(f: Scanner.Found, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val address = Address.format(f.host, f.port)
    val name = f.ident?.name(ctx, f.port) ?: ctx.getString(R.string.dev_new, address)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (f.allowed) kindIcon(f.ident?.kind(f.port) ?: DeviceKind.Unknown) else Icons.Rounded.Lock, null, tint = C.SubText)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(name, color = C.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                address + " · " + stringResource(if (f.allowed) R.string.devices_ready else R.string.devices_needs_allow),
                color = C.SubText, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Rounded.Add, stringResource(R.string.devices_add), tint = C.Accent)
    }
}

@Composable
private fun AddDeviceDialog(onDismiss: () -> Unit, onAdd: (String, Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(stringResource(R.string.devices_add_address)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it; bad = false }, singleLine = true, isError = bad,
                    label = { Text(stringResource(R.string.address_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(if (bad) R.string.address_bad else R.string.devices_address_help),
                    color = if (bad) C.Red else C.SubText, fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val t = Address.parse(text)
                if (t == null) bad = true else onAdd(t.first, t.second)
            }) { Text(stringResource(R.string.connect)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RenameDialog(d: Device, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(d.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(stringResource(R.string.devices_rename)) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(40) }, singleLine = true,
                label = { Text(stringResource(R.string.devices_name)) },
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
