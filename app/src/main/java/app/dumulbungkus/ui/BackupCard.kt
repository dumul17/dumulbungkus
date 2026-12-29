package app.dumulbungkus.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.dumulbungkus.backup.Backup
import app.dumulbungkus.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun backupFileName(withLogin: Boolean): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    return "bungkus-backup-$stamp${if (withLogin) "-login" else ""}.json"
}

/**
 * Kartu Cadangan di tab Lainnya: Ekspor (pengaturan + riwayat, login opsional dan dienkripsi dengan kata sandi) dan
 * Impor (berkas terenkripsi minta kata sandi, lalu ringkasan sebelum diterapkan). Hanya Impor yang nonaktif selama
 * [busy] (ada unduhan berjalan atau dijeda), karena login dan pengaturan berubah di tengah unduhan akan
 * mengacaukannya; Ekspor dan saklar login tetap bisa dipakai.
 * [onApplied] dipanggil setelah impor diterapkan supaya layar membaca ulang status akun dan data.
 */
@Composable
internal fun BackupCard(busy: Boolean, onApplied: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var withLogin by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var askExportPass by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) } // v0.36.629: isi sudah disegel sebelum pemilih dibuka
    var encryptedText by remember { mutableStateOf<String?>(null) }
    var wrongPass by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Backup.Payload?>(null) }

    fun say(@StringRes res: Int, vararg args: Any) {
        GlassToast.makeText(ctx, ctx.getString(res, *args), Toast.LENGTH_LONG).show()
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val out = pendingExport
        pendingExport = null
        if (uri != null) {
            if (out == null) {
                // v0.36.629: proses mati selagi pemilih terbuka = isi segel hilang. Berkas kosong buatan
                // pemilih dibuang dan user diberi tahu; tidak pernah menulis cadangan polos pengganti
                scope.launch(Dispatchers.IO) { PickerExport.buangSisaPemilih(ctx, uri) }
                say(R.string.picker_state_lost)
            } else {
                scope.launch {
                    working = true
                    val err: String? = withContext(Dispatchers.IO) {
                        when (val h = PickerExport.tulis(ctx, uri, out.toByteArray(Charsets.UTF_8), ctx.getString(R.string.br_backup_write_fail))) {
                            PickerExport.HasilTulis.Ok -> null
                            is PickerExport.HasilTulis.Gagal -> h.pesan
                        }
                    }
                    working = false
                    if (err == null) say(R.string.backup_export_ok) else say(R.string.backup_export_fail, err)
                }
            }
        }
    }

    // v0.36.629: bangun + segel SEBELUM pemilih dibuka (pola ekspor vault). Dulu saklar login dan kata sandi
    // hanya remember: proses mati di pemilih membuat berkas bernama "-login" berisi cadangan polos.
    fun startExport(pass: String?) {
        val login = withLogin
        scope.launch {
            working = true
            val sealed: Pair<String?, String?> = withContext(Dispatchers.IO) {
                try {
                    val plain = Backup.build(ctx, login)
                    val out = if (login) {
                        Backup.encrypt(plain, (pass ?: throw IllegalStateException(ctx.getString(R.string.br_backup_empty_password))).toCharArray())
                    } else {
                        plain
                    }
                    if (Backup.fitsLimit(out)) {
                        out to null
                    } else {
                        null to ctx.getString(R.string.backup_export_too_big)
                    }
                } catch (e: Exception) {
                    null to (e.message ?: e.javaClass.simpleName)
                }
            }
            working = false
            val out = sealed.first
            val err = sealed.second
            if (out == null) {
                say(R.string.backup_export_fail, err ?: "")
            } else {
                pendingExport = out
                create.launch(backupFileName(login))
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                working = true
                val text: String? = withContext(Dispatchers.IO) {
                    try {
                        ctx.contentResolver.openInputStream(uri)?.use { Backup.readText(it) }
                    } catch (e: Exception) {
                        null
                    }
                }
                working = false
                if (text == null) {
                    say(R.string.backup_import_unreadable)
                } else if (Backup.isEncrypted(text)) {
                    wrongPass = false
                    encryptedText = text
                } else {
                    try {
                        pending = Backup.parse(text, allowLogin = false)
                    } catch (e: Exception) {
                        say(R.string.backup_import_invalid, e.message ?: "")
                    }
                }
            }
        }
    }

    if (askExportPass) {
        var p1 by remember { mutableStateOf("") }
        var p2 by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askExportPass = false },
            title = { Text(stringResource(R.string.backup_pass_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_pass_msg, Backup.MIN_PASSWORD))
                    OutlinedTextField(
                        value = p1,
                        onValueChange = { p1 = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.backup_pass_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    OutlinedTextField(
                        value = p2,
                        onValueChange = { p2 = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.backup_pass_again)) },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = p1.length >= Backup.MIN_PASSWORD && p1 == p2,
                    onClick = {
                        askExportPass = false
                        startExport(p1)
                    },
                ) { Text(stringResource(R.string.backup_export)) }
            },
            dismissButton = {
                TextButton(onClick = { askExportPass = false }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }

    encryptedText?.let { enc ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { encryptedText = null },
            title = { Text(stringResource(R.string.backup_import_pass_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_import_pass_msg))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = {
                            pass = it
                            wrongPass = false
                        },
                        singleLine = true,
                        isError = wrongPass,
                        label = { Text(stringResource(R.string.backup_pass_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (wrongPass) {
                        Text(
                            text = stringResource(R.string.backup_wrong_pass),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pass.isNotEmpty() && !working,
                    onClick = {
                        scope.launch {
                            working = true
                            val result: Pair<String?, String?> = withContext(Dispatchers.IO) {
                                try {
                                    Backup.decrypt(enc, pass.toCharArray()) to null
                                } catch (e: Exception) {
                                    null to (e.message ?: e.javaClass.simpleName)
                                }
                            }
                            working = false
                            val plain = result.first
                            val err = result.second
                            if (err != null) {
                                encryptedText = null
                                say(R.string.backup_import_invalid, err)
                            } else if (plain == null) {
                                wrongPass = true
                            } else {
                                encryptedText = null
                                try {
                                    pending = Backup.parse(plain, allowLogin = true)
                                } catch (e: Exception) {
                                    say(R.string.backup_import_invalid, e.message ?: "")
                                }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.backup_import)) }
            },
            dismissButton = {
                TextButton(onClick = { encryptedText = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }

    pending?.let { p ->
        val parts = buildList {
            if (p.hasSettings) add(ctx.getString(R.string.backup_has_settings))
            if (p.historyCount > 0) add(ctx.getString(R.string.backup_has_history, p.historyCount))
            if (p.hasTera) add(ctx.getString(R.string.backup_has_tera))
            if (p.loginDropped) add(ctx.getString(R.string.backup_login_plain_dropped))
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = { Text(stringResource(R.string.backup_import_msg, parts.joinToString("\n") { "\u2022 $it" })) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    // v0.36.707: dialog bisa hidup lebih lama dari keadaan busy saat berkas dipilih;
                    // unduhan yang mulai sesudahnya tidak boleh ditimpa login/pengaturan impor
                    if (busy) return@TextButton
                    Backup.apply(ctx, p)
                    pending = null
                    onApplied()
                    say(R.string.backup_import_ok)
                }) { Text(stringResource(R.string.backup_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }

    // Ekspor hanya membaca data app, jadi aman selama unduhan berjalan (juga dijeda). Impor menimpa login dan
    // pengaturan yang dibaca unduhan itu (cookie dibaca ulang tiap permintaan), jadi ikut dikunci oleh [busy]
    val enabled = !working
    val importEnabled = !busy && !working
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val ringkas = stringResource(
        when {
            working -> R.string.backup_ringkas_proses
            busy -> R.string.backup_ringkas_kunci
            else -> R.string.backup_ringkas
        },
    )
    LainnyaBaris(R.drawable.ic_cloud_upload, stringResource(R.string.backup_title), ringkas, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.backup_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = withLogin, onCheckedChange = { withLogin = it }, enabled = enabled)
            Text(
                text = stringResource(R.string.backup_with_login),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (withLogin) {
            Text(
                text = stringResource(R.string.backup_login_warn),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(
            onClick = { if (withLogin) askExportPass = true else startExport(null) },
            enabled = enabled,
        ) { Text(stringResource(R.string.backup_export)) }
        OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = importEnabled) {
            Text(stringResource(R.string.backup_import))
        }
        if (busy) {
            Text(
                text = stringResource(R.string.backup_import_busy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
