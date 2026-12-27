// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.app.Activity
import android.app.KeyguardManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon as AndroidIcon
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.launch

/** Settings › Laptop: off by default; everything else appears once it's on. */
@Composable
fun LaptopSettings() {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var manual by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var powerMenu by remember { mutableStateOf(false) }

    fun test() {
        if (testing) return
        testing = true
        scope.launch {
            val r = PcLink.test()
            testing = false
            PcFeedback.show(r.ok, if (r.ok) ctx.getString(R.string.pc_test_ok) else PcLink.describe(ctx, r))
        }
    }

    fun scan() {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { code ->
                val p = PcPairing.parse(code.rawValue.orEmpty())
                if (p == null) {
                    PcFeedback.show(false, ctx.getString(R.string.pair_not_hwd))
                } else {
                    PcLink.pair(ctx, p)
                    PcFeedback.show(true, ctx.getString(R.string.pair_done, p.host))
                    test()
                }
            }
            .addOnFailureListener { PcFeedback.show(false, ctx.getString(R.string.pair_scan_failed)) }
    }

    Section(stringResource(R.string.pc_title))
    SwitchRow(stringResource(R.string.pc_enable), stringResource(R.string.pc_enable_sub), PcLink.enabled) {
        buzz(view)
        PcLink.setEnabled(ctx, it)
    }
    if (!PcLink.enabled) return

    // Status line + Test
    val st = PcLink.lastStatus
    val (dot, text) = when {
        !PcLink.hasToken -> C.Gray to stringResource(R.string.pc_status_unpaired)
        testing -> C.Gray to stringResource(R.string.pc_checking)
        st == null -> C.Gray to stringResource(R.string.pc_status_untested)
        st.ok -> C.Green to stringResource(R.string.pc_status_ok, PcLink.host)
        else -> C.Red to PcLink.describe(ctx, st)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(C.Surface)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).background(dot, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(text, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (testing) CircularProgressIndicator(Modifier.size(18.dp).padding(end = 4.dp), strokeWidth = 2.dp, color = C.Accent)
        else TextButton(onClick = { buzz(view); test() }, enabled = PcLink.hasToken) {
            Text(stringResource(R.string.pc_test), color = C.Accent, fontWeight = FontWeight.SemiBold)
        }
    }

    // Pair with QR (primary) + manual entry
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(C.Accent).clickable { buzz(view); scan() }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.QrCodeScanner, null, tint = C.AccentText, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pc_pair_qr), color = C.AccentText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(
            Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(C.Surface).clickable { manual = true }.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.pc_manual), color = C.Text, fontSize = 15.sp) }
    }
    Text(
        stringResource(R.string.pc_pair_help), color = C.SubText, fontSize = 12.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
    )

    ClickRow(stringResource(R.string.pc_address), PcLink.host + ":" + PcLink.port) { manual = true }
    ClickRow(stringResource(R.string.pc_token), if (PcLink.hasToken) PcLink.tokenHint() else stringResource(R.string.pc_not_set)) { manual = true }

    Box {
        ClickRow(stringResource(R.string.pm_title), stringResource(powerLabel(PcLink.powerMode))) { powerMenu = true }
        DropdownMenu(expanded = powerMenu, onDismissRequest = { powerMenu = false }) {
            PowerMode.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(stringResource(powerLabel(m))) },
                    leadingIcon = { Icon(powerIcon(m), null, tint = if (m == PcLink.powerMode) C.Accent else C.Icon) },
                    onClick = {
                        powerMenu = false
                        PcLink.setPowerMode(ctx, m)
                    },
                )
            }
        }
    }
    Text(
        stringResource(R.string.pm_help), color = C.SubText, fontSize = 12.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp),
    )

    if (Build.VERSION.SDK_INT >= 33) {
        ClickRow(stringResource(R.string.tile_add), stringResource(R.string.tile_add_sub)) {
            val sbm = ctx.getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(ctx, LockTileService::class.java), ctx.getString(R.string.tile_label),
                AndroidIcon.createWithResource(ctx, R.drawable.ic_tile_lock), ctx.mainExecutor,
            ) { }
        }
    }

    if (manual) ManualDialog(onDismiss = { manual = false }) { manual = false; test() }
}

/** Address, token and (optional) admin key by hand; a pasted hwd://pair link fills everything. */
@Composable
private fun ManualDialog(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    var address by remember { mutableStateOf(PcLink.host + ":" + PcLink.port) }
    var token by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    fun pasted(t: String): Boolean {
        val p = PcPairing.parse(t) ?: return false
        address = p.host + ":" + p.port
        token = p.token
        admin = p.adminKey
        return true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(stringResource(R.string.pc_manual_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = address, onValueChange = { if (!pasted(it)) address = it.trim(); bad = false }, singleLine = true, isError = bad,
                    label = { Text(stringResource(R.string.pc_address)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = token, onValueChange = { if (!pasted(it)) token = it.trim() }, singleLine = true,
                    label = { Text(stringResource(R.string.pc_token)) },
                    placeholder = { Text(if (PcLink.hasToken) stringResource(R.string.pc_keep) else "") },
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = admin, onValueChange = { if (!pasted(it)) admin = it.trim() }, singleLine = true,
                    label = { Text(stringResource(R.string.admin_key_label)) },
                    placeholder = { Text(if (PcLink.hasAdminKey) stringResource(R.string.pc_keep) else stringResource(R.string.pc_optional)) },
                    visualTransformation = PasswordVisualTransformation(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(if (bad) R.string.pc_address_bad else R.string.pc_paste_link_help),
                    color = if (bad) C.Red else C.SubText, fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = Address.parse(address.removePrefix("http://"))
                if (a == null) {
                    bad = true
                } else {
                    PcLink.setAddress(ctx, a.first, if (address.contains(':')) a.second else 8765)
                    if (token.isNotEmpty()) PcLink.setToken(ctx, token)
                    if (admin.isNotEmpty()) PcLink.setAdminKey(ctx, admin)
                    onSaved()
                }
            }) { Text(stringResource(R.string.rb_link_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Version › 7 taps › fingerprint or the phone's PIN, then Admin. Android 10+ uses BiometricPrompt with the
 * device credential as fallback; older phones get the lock screen's own confirm screen.
 */
@Composable
fun rememberAdminGate(onUnlocked: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) onUnlocked()
    }
    return remember(ctx) {
        {
            val km = ctx.getSystemService(KeyguardManager::class.java)
            if (!km.isDeviceSecure) {
                PcFeedback.show(false, ctx.getString(R.string.admin_need_lock))
            } else if (Build.VERSION.SDK_INT >= 29) {
                val b = BiometricPrompt.Builder(ctx)
                    .setTitle(ctx.getString(R.string.admin_title))
                    .setSubtitle(ctx.getString(R.string.admin_prompt))
                if (Build.VERSION.SDK_INT >= 30) {
                    b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                } else {
                    @Suppress("DEPRECATION")
                    b.setDeviceCredentialAllowed(true)
                }
                b.build().authenticate(
                    CancellationSignal(), ctx.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlocked()
                    },
                )
            } else {
                @Suppress("DEPRECATION")
                km.createConfirmDeviceCredentialIntent(ctx.getString(R.string.admin_title), ctx.getString(R.string.admin_prompt))
                    ?.let { legacy.launch(it) }
            }
        }
    }
}
