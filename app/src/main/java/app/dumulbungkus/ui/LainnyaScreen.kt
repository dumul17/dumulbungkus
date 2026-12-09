package app.dumulbungkus.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dumulbungkus.CookieStore
import app.dumulbungkus.DlSession
import app.dumulbungkus.DriveAuth
import app.dumulbungkus.History
import app.dumulbungkus.LoginActivity
import app.dumulbungkus.Prefs
import app.dumulbungkus.R
import app.dumulbungkus.Sessions

/** Berapa catatan unduhan yang langsung tampil di kartu Data; sisanya lewat "Tampilkan semua". */
private const val SESSIONS_PREVIEW = 3

private const val REPO_URL = "https://github.com/dumul17/dumulbungkus"
private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"

/**
 * Tab Lainnya (Fase 2): kartu Akun (TeraBox dan Google: status, Login, Keluar), Tentang (nama, versi, sumber yang
 * didukung), Lisensi (GPL-3.0), dan pustaka yang dipakai. Pengaturan unduhan dan donasi menyusul.
 * Teks yang dicek tes: `versi X.Y.Z` dan `GPL-3.0` (`tes lihat Lainnya "versi" "GPL-3.0"`).
 */
@Composable
fun LainnyaScreen(
    versionName: String,
    busy: Boolean,
    googleRev: Int,
    onGoogleLogin: () -> Unit,
    /** Login TeraBox/Google berubah dari tab ini: layar induk membaca ulang status (titik di lonceng, menu akun). */
    onAccountsChanged: () -> Unit,
    /** Lanjutkan unduhan dari satu catatan (zip-nya sudah diketahui, tanpa pemilih zip). */
    onResumeSession: (DlSession) -> Unit,
    /** Naik tiap catatan unduhan berubah di luar layar ini (unduhan baru dicatat, catatan dihapus dari dialog). */
    sessionsRev: Int,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    // status login dibaca ulang saat layar kembali terlihat (mis. setelah menutup layar Login TeraBox)
    var teraIn by remember { mutableStateOf(CookieStore.load(ctx).isNotEmpty()) }
    var googleIn by remember { mutableStateOf(DriveAuth.signedIn(ctx)) }
    var askLogout by remember { mutableStateOf<String?>(null) } // "tera", "google", "history", atau "sessions"
    // penghitung Data (riwayat, catatan unduhan): dihitung ulang tiap berubah dan tiap layar kembali terlihat
    var dataRev by remember { mutableIntStateOf(0) }
    val histCount = remember(dataRev) { History.load(ctx).size }
    val sessions = remember(dataRev, sessionsRev) { Sessions.load(ctx) }
    val sessCount = sessions.size
    // Lanjutkan hanya untuk mode zip (catatan juga cuma dibuat di mode zip); dibaca ulang bersama penghitung
    val zipMode = remember(dataRev) { !Prefs.toFolder(ctx) }
    var showAllSessions by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        teraIn = CookieStore.load(ctx).isNotEmpty()
        googleIn = DriveAuth.signedIn(ctx)
        dataRev++
    }
    LaunchedEffect(googleRev) { googleIn = DriveAuth.signedIn(ctx) }
    fun open(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(ctx, R.string.about_open_fail, Toast.LENGTH_SHORT).show()
        }
    }
    when (askLogout) {
        "tera" -> AlertDialog(
            onDismissRequest = { askLogout = null },
            title = { Text(stringResource(R.string.terabox_logout_title)) },
            text = { Text(stringResource(R.string.terabox_logout_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    CookieStore.signOut(ctx)
                    teraIn = false
                    askLogout = null
                    onAccountsChanged()
                }) { Text(stringResource(R.string.google_logout_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askLogout = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
        "google" -> AlertDialog(
            onDismissRequest = { askLogout = null },
            title = { Text(stringResource(R.string.google_logout_title)) },
            text = { Text(stringResource(R.string.google_logout_msg, DriveAuth.email(ctx).ifEmpty { "Google" })) },
            confirmButton = {
                TextButton(onClick = {
                    DriveAuth.signOut(ctx)
                    googleIn = false
                    askLogout = null
                    onAccountsChanged()
                }) { Text(stringResource(R.string.google_logout_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askLogout = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
        "history" -> AlertDialog(
            onDismissRequest = { askLogout = null },
            title = { Text(stringResource(R.string.data_clear_history_title)) },
            text = { Text(stringResource(R.string.data_clear_history_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    History.clear(ctx)
                    dataRev++
                    askLogout = null
                    Toast.makeText(ctx, R.string.data_history_cleared, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.data_clear_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askLogout = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
        "sessions" -> AlertDialog(
            onDismissRequest = { askLogout = null },
            title = { Text(stringResource(R.string.data_clear_sessions_title)) },
            text = { Text(stringResource(R.string.data_clear_sessions_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    Sessions.clear(ctx)
                    dataRev++
                    askLogout = null
                    Toast.makeText(ctx, R.string.data_sessions_cleared, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.data_clear_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askLogout = null }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AccountCard(
            title = R.string.account_terabox_title,
            status = if (teraIn) R.string.account_terabox_ok else R.string.account_terabox_no,
            loggedIn = teraIn,
            buttonText = if (teraIn) R.string.account_terabox_logout else R.string.account_terabox_login,
            enabled = !busy,
            onClick = {
                if (teraIn) {
                    askLogout = "tera"
                } else {
                    ctx.startActivity(Intent(ctx, LoginActivity::class.java))
                }
            },
        )
        AccountCard(
            title = R.string.account_google_title,
            status = if (googleIn) R.string.account_google_ok else R.string.account_google_no,
            loggedIn = googleIn,
            buttonText = if (googleIn) R.string.account_google_logout else R.string.account_google_login,
            enabled = !busy,
            onClick = { if (googleIn) askLogout = "google" else onGoogleLogin() },
        )
        if (busy) {
            Text(
                text = stringResource(R.string.account_busy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Section {
            Text(text = stringResource(R.string.data_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.data_desc, histCount, sessCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (sessions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.data_sessions_list_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                val shown = if (showAllSessions) sessions else sessions.take(SESSIONS_PREVIEW)
                for (s in shown) {
                    key(s.zipUri, s.link) {
                        SessionRow(
                            s = s,
                            // zip hanya dilanjutkan dari mode zip (seperti tombol di Antrean); folder dari mode mana pun
                            canResume = !busy && (s.folder || zipMode),
                            onResume = { onResumeSession(s) },
                            onRemove = {
                                Sessions.removeSession(ctx, s)
                                dataRev++
                                Toast.makeText(ctx, R.string.data_session_removed, Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
                if (sessions.size > SESSIONS_PREVIEW) {
                    TextButton(onClick = { showAllSessions = !showAllSessions }) {
                        Text(
                            if (showAllSessions) {
                                stringResource(R.string.data_sessions_less)
                            } else {
                                stringResource(R.string.data_sessions_more, sessions.size)
                            },
                        )
                    }
                }
                if (!zipMode && sessions.any { !it.folder }) {
                    Text(
                        text = stringResource(R.string.data_sessions_tofolder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (busy) {
                    Text(
                        text = stringResource(R.string.account_busy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(onClick = { askLogout = "history" }, enabled = histCount > 0) {
                Text(stringResource(R.string.data_clear_history))
            }
            OutlinedButton(onClick = { askLogout = "sessions" }, enabled = !busy && sessCount > 0) {
                Text(stringResource(R.string.data_clear_sessions))
            }
        }
        BackupCard(
            busy = busy,
            onApplied = {
                teraIn = CookieStore.load(ctx).isNotEmpty()
                googleIn = DriveAuth.signedIn(ctx)
                dataRev++
                onAccountsChanged()
            },
        )
        Section {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.version_fmt, versionName),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = stringResource(R.string.about_desc), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(R.string.about_sources),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { open(REPO_URL) }) { Text(stringResource(R.string.about_source_code)) }
        }
        Section {
            Text(text = stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.about_license_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(text = stringResource(R.string.about_license_desc), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { open(LICENSE_URL) }) { Text(stringResource(R.string.about_license_read)) }
        }
        Section {
            Text(text = stringResource(R.string.about_libs_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.about_libs_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Satu kartu per akun: ikon + judul, satu baris status, tombol pil (Login atau Keluar). */
@Composable
private fun AccountCard(
    title: Int,
    status: Int,
    loggedIn: Boolean,
    buttonText: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Section {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.ic_account_circle),
                contentDescription = null,
                tint = if (loggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(end = 8.dp).size(28.dp),
            )
            Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
        Text(
            text = stringResource(status),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onClick, enabled = enabled) { Text(stringResource(buttonText)) }
    }
}

/** Satu catatan unduhan: judul, jumlah file dan kapan, dengan Lanjutkan dan Hapus catatan. */
@Composable
private fun SessionRow(s: DlSession, canResume: Boolean, onResume: () -> Unit, onRemove: () -> Unit) {
    val replaced = s.replacedBy.isNotEmpty()
    val ago = remember(s) {
        DateUtils.getRelativeTimeSpanString(s.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    Column {
        SessionKind(s.folder)
        Text(
            text = s.title.ifEmpty { s.zipName.ifEmpty { s.link } },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (s.folder) {
                stringResource(R.string.data_session_info_folder, s.paths.size, s.zipName.ifEmpty { "-" }, ago)
            } else {
                stringResource(R.string.data_session_info, s.paths.size, ago)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (replaced) {
            Text(
                text = stringResource(R.string.data_session_replaced),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row {
            if (!replaced) {
                TextButton(onClick = onResume, enabled = canResume) { Text(stringResource(R.string.data_session_resume)) }
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.data_session_remove)) }
        }
    }
}

/** v0.35.52: penanda jenis catatan (ikon + label), supaya catatan zip dan catatan folder tidak tertukar. */
@Composable
internal fun SessionKind(folder: Boolean) {
    val color = if (folder) MaterialTheme.colorScheme.primary else Color(0xFFB69CFF)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(if (folder) R.drawable.ic_folder else R.drawable.ic_archive),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringResource(if (folder) R.string.data_session_kind_folder else R.string.data_session_kind_zip),
            style = MaterialTheme.typography.labelMedium,
            color = color,
        )
    }
}

@Composable
internal fun Section(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}
