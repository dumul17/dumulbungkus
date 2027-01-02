package app.dumulbungkus.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import app.dumulbungkus.ui.BubbleService
import app.dumulbungkus.extract.CookieStore
import app.dumulbungkus.core.ActivityTargets
import app.dumulbungkus.core.DownloadDns
import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.extract.Extractors
import app.dumulbungkus.storage.History
import app.dumulbungkus.extract.LoginActivity
import app.dumulbungkus.download.ParallelCooldown
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.download.DownloadService
import app.dumulbungkus.R
import app.dumulbungkus.download.ScheduleGate
import app.dumulbungkus.ui.SpeedTest
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.core.TeraBoxSource
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.BorderStroke

private const val REPO_URL = "https://github.com/dumul17/dumulbungkus"
private const val LICENSE_URL = "$REPO_URL/blob/main/LICENSE"
private const val ISSUES_URL = "$REPO_URL/issues/new"
private const val TELEGRAM_URL = "https://t.me/dumul17"
private const val TRAKTEER_URL = "https://trakteer.id/dumul/tip"
private const val SITE_URL = "https://dumul.web.id"
private const val PRIVACY_URL = "$SITE_URL/privacy.html"
private const val TERMS_URL = "$SITE_URL/terms.html"

/**
 * Tab Lainnya (Fase 2): kartu Akun (TeraBox dan Google Drive lewat browser mini), Tentang (nama, versi, sumber yang
 * didukung, pembuat, kode sumber, Laporkan Bug & Saran), Dukungan, Lisensi (GPL-3.0), dan pustaka yang dipakai.
 * v0.36.479-483: enam kategori ([LainnyaKategori]) berisi baris ringkas ([LainnyaBaris]); rincian dibuka di tempat.
 * v0.36.45: Dukungan dan Tentang berbentuk daftar baris ([LinkRow]: ikon, judul, keterangan, penanda buka di luar app).
 * v0.36.46: baris Donasi dan baris Telegram. v0.36.392: Donasi membuka halaman Trakteer (QR DANA dicopot).
 * v0.36.393: baris Kebijakan Privasi dan Ketentuan Layanan (dumul.web.id) di Tentang, buat verifikasi Google.
 * Teks yang dicek tes: `versi X.Y.Z` dan `GPL-3.0` (`tes lihat Lainnya "versi" "GPL-3.0"`).
 */
@Composable
fun LainnyaScreen(
    versionName: String,
    busy: Boolean,
    /** Login TeraBox berubah dari tab ini: layar induk diberi tahu. */
    onAccountsChanged: () -> Unit,
    /** Naik tiap riwayat unduhan berubah di luar layar ini (unduhan baru dicatat, catatan dihapus dari dialog). */
    sessionsRev: Int,
    /** Cek pembaruan manual (hasilnya ditangani layar induk: dialog update atau toast). */
    onCheckUpdate: () -> Unit,
    checkingUpdate: Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    // status login dibaca ulang saat layar kembali terlihat (mis. setelah menutup layar Login TeraBox)
    var teraIn by remember { mutableStateOf(CookieStore.load(ctx).isNotEmpty()) }
    var askLogout by remember { mutableStateOf<String?>(null) } // "tera", "history", atau "sessions"
    // penghitung Data (riwayat, catatan unduhan): dihitung ulang tiap berubah dan tiap layar kembali terlihat
    var dataRev by remember { mutableIntStateOf(0) }
    val histCount = remember(dataRev) { History.load(ctx).size }
    val sessions = remember(dataRev, sessionsRev) { Sessions.load(ctx) }
    val sessCount = sessions.size
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        teraIn = CookieStore.load(ctx).isNotEmpty()
        dataRev++
    }
    fun open(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            GlassToast.makeText(ctx, R.string.about_open_fail, Toast.LENGTH_SHORT).show()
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
                }) { Text(stringResource(R.string.account_btn_logout)) }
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
                    CatatanDebug.hapus() // v0.36.735: log debug ikut riwayat link
                    dataRev++
                    askLogout = null
                    GlassToast.makeText(ctx, R.string.data_history_cleared, Toast.LENGTH_SHORT).show()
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
                    GlassToast.makeText(ctx, R.string.data_sessions_cleared, Toast.LENGTH_SHORT).show()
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
        Text(
            text = stringResource(R.string.lainnya_header),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        LainnyaKategori(R.string.lainnya_kat_akun, catatan = if (busy) stringResource(R.string.account_busy) else null) {
            AccountCard(
                title = R.string.account_terabox_title,
                rincian = if (teraIn) R.string.account_terabox_ok else R.string.account_terabox_no,
                loggedIn = teraIn,
                buttonText = if (teraIn) R.string.account_btn_logout else R.string.account_btn_login,
                enabled = !busy,
                onClick = {
                    if (teraIn) {
                        askLogout = "tera"
                    } else {
                        ctx.startActivity(Intent(ctx, LoginActivity::class.java))
                    }
                },
            )
            LainnyaGaris()
            AccountCard(
                title = R.string.account_google_title,
                rincian = R.string.account_google_desc,
                loggedIn = false,
                status = R.string.account_google_status,
                buttonText = R.string.account_google_open,
                enabled = !busy,
                onClick = {
                    // v0.36.647: login Google di browser mini; cookie-nya dipakai Cek link Drive privat.
                    ctx.startActivity(
                        Intent().setClassName(ctx, ActivityTargets.BROWSER).putExtra("url", "https://drive.google.com/").putExtra(ActivityTargets.EXTRA_FORCE_NORMAL_TAB, true),
                    )
                },
            )
        }
        LainnyaKategori(R.string.lainnya_kat_tampilan) {
            TemaCard()
            LainnyaGaris()
            BubbleSection()
        }
        LainnyaKategori(R.string.lainnya_kat_unduhan) {
            ModeUnduhSection() // tanpa sumber paralel: tidak tampil, termasuk garisnya
            DnsUnduhanSection()
            LainnyaGaris()
            HlsSection()
            LainnyaGaris()
            ScheduleSection()
            LainnyaGaris()
            LowBatterySection()
        }
        LainnyaKategori(R.string.lainnya_kat_browser) {
            DefaultBrowserSection()
        }
        LainnyaKategori(R.string.lainnya_kat_data) {
            DataSection(
                histCount = histCount,
                sessCount = sessCount,
                busy = busy,
                onClearHistory = { askLogout = "history" },
                onClearSessions = { askLogout = "sessions" },
            )
            LainnyaGaris()
            // v0.36.411: pintu ke brankas password pindah ke menu browser (BrowserMenu, id "password")
            BackupCard(
                busy = busy,
                onApplied = {
                    teraIn = CookieStore.load(ctx).isNotEmpty()
                    dataRev++
                    onAccountsChanged()
                },
            )
            LainnyaGaris()
            LogDebugSection(dataRev)
            LainnyaGaris()
            UpdateSection(checkingUpdate, onCheckUpdate)
        }
        LainnyaKategori(R.string.lainnya_kat_tentang) {
            LinkRow(R.drawable.ic_card_giftcard, R.string.donate_title, R.string.donate_desc) { open(TRAKTEER_URL) }
            LainnyaGaris()
            LinkRow(R.drawable.ic_star, R.string.support_star_title, R.string.support_star_desc) { open(REPO_URL) }
            LainnyaGaris()
            TentangKepala(versionName)
            LainnyaGaris()
            LinkRow(R.drawable.ic_code, R.string.about_code_title, R.string.about_code_desc) { open(REPO_URL) }
            LainnyaGaris()
            LinkRow(R.drawable.ic_link, R.string.about_telegram_title, R.string.about_telegram_desc) { open(TELEGRAM_URL) }
            LainnyaGaris()
            LinkRow(R.drawable.ic_bug_report, R.string.about_report_title, R.string.about_report_desc) { open(ISSUES_URL) }
            LainnyaGaris()
            LinkRow(R.drawable.ic_shield, R.string.about_privacy_title, R.string.about_privacy_desc) { open(PRIVACY_URL) }
            LainnyaGaris()
            LinkRow(R.drawable.ic_description, R.string.about_terms_title, R.string.about_terms_desc) { open(TERMS_URL) }
            LainnyaGaris()
            LisensiSection { open(LICENSE_URL) }
            LainnyaGaris()
            TentangKaki()
        }
    }
}

/** v0.36.483: identitas app di dalam kategori Dukungan & tentang. Logo dipakai apa adanya (Image, tanpa tint). */
@Composable
private fun TentangKepala(versionName: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(R.drawable.ic_bungkus),
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp).size(40.dp),
            )
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge.copy(brush = Brush.horizontalGradient(Cyber.Brand)),
                )
                Text(
                    text = stringResource(R.string.version_fmt, versionName),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(text = stringResource(R.string.about_desc), style = MaterialTheme.typography.bodySmall)
        Text(
            text = stringResource(R.string.about_sources),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = stringResource(R.string.about_made_by), style = MaterialTheme.typography.bodySmall)
    }
}

/** v0.36.483: ketuk baris = buka teks lisensi; chevron = penjelasan singkatnya. */
@Composable
private fun LisensiSection(onBaca: () -> Unit) {
    var terbuka by rememberSaveable { mutableStateOf(false) }
    LainnyaBaris(
        R.drawable.ic_description,
        stringResource(R.string.about_license_title) + " " + stringResource(R.string.about_license_name),
        stringResource(R.string.about_license_read),
        onBaca,
        Modifier.padding(horizontal = 16.dp),
    ) {
        IconButton(onClick = { terbuka = !terbuka }) { LainnyaPanah(terbuka) }
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.about_license_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** v0.36.483: kaki kategori: pustaka dan ikon, lalu diag proses/APK. */
@Composable
private fun TentangKaki() {
    val ctx = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = stringResource(R.string.about_libs_title), style = MaterialTheme.typography.labelMedium)
        Text(
            text = stringResource(R.string.about_libs_desc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // v0.36.66: kapan proses ini mulai dan kapan APK-nya dipasang. Proses lebih tua dari APK = proses lama masih hidup
        // (state di memori milik build sebelumnya: fitur patch baru bisa tidak jalan sampai app di-force close).
        val (procAt, apkAt) = remember { processAndInstallTimes(ctx) }
        Text(
            text = stringResource(R.string.diag_process_fmt, procAt.first, apkAt.first),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (procAt.second != 0L && apkAt.second != 0L && procAt.second < apkAt.second) {
            Text(
                text = stringResource(R.string.diag_process_stale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** v0.36.699: log debug aman-bagikan (ring buffer memori, kolom daftar putih). */
@Composable
private fun LogDebugSection(dataRev: Int) {
    val ctx = LocalContext.current
    var terbuka by rememberSaveable { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    val jumlah = remember(dataRev, rev, terbuka) { CatatanDebug.jumlah() }
    LainnyaBaris(R.drawable.ic_bug_report, stringResource(R.string.log_debug_title), stringResource(R.string.log_debug_ringkas, jumlah), { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.log_debug_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val isi = remember(dataRev, rev, terbuka) { CatatanDebug.teks() }
        if (isi.isNotEmpty()) {
            Text(
                text = isi,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("log", CatatanDebug.teks()))
                },
                enabled = jumlah > 0,
            ) { Text(stringResource(R.string.log_debug_copy)) }
            OutlinedButton(
                onClick = {
                    val kirim = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, CatatanDebug.teks())
                    }
                    try {
                        ctx.startActivity(Intent.createChooser(kirim, null))
                    } catch (_: Exception) {
                    }
                },
                enabled = jumlah > 0,
            ) { Text(stringResource(R.string.log_debug_share)) }
            OutlinedButton(
                onClick = { CatatanDebug.hapus(); rev++ },
                enabled = jumlah > 0,
            ) { Text(stringResource(R.string.log_debug_clear)) }
        }
    }
}

/** v0.36.482: baris Data (hitungan) dengan dua tombol hapus di rincian; dialog konfirmasinya milik [LainnyaScreen]. */
@Composable
private fun DataSection(histCount: Int, sessCount: Int, busy: Boolean, onClearHistory: () -> Unit, onClearSessions: () -> Unit) {
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val ringkas = stringResource(R.string.data_ringkas, histCount, sessCount) +
        (if (busy && sessCount > 0) stringResource(R.string.data_ringkas_kunci) else "")
    LainnyaBaris(R.drawable.ic_history, stringResource(R.string.data_title), ringkas, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.data_desc, histCount, sessCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // v0.35.58: daftar riwayat unduhan pindah ke tab Antrean (Lanjutkan itu aksi unduh); di sini tinggal hitungan dan hapus
        if (sessCount > 0) {
            Text(
                text = stringResource(R.string.data_sessions_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onClearHistory, enabled = histCount > 0) {
            Text(stringResource(R.string.data_clear_history))
        }
        OutlinedButton(onClick = onClearSessions, enabled = !busy && sessCount > 0) {
            Text(stringResource(R.string.data_clear_sessions))
        }
    }
}

/** v0.36.482: baris Pembaruan (status saklar) dengan saklar dan tombol cek di rincian. */
@Composable
private fun UpdateSection(checkingUpdate: Boolean, onCheckUpdate: () -> Unit) {
    val ctx = LocalContext.current
    var autoUpdate by remember { mutableStateOf(Prefs.updateAuto(ctx)) }
    var betaUpdate by remember { mutableStateOf(Prefs.updateBeta(ctx)) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val ringkas = if (checkingUpdate) {
        stringResource(R.string.update_checking)
    } else {
        stringResource(
            R.string.update_ringkas,
            stringResource(if (autoUpdate) R.string.lainnya_status_nyala else R.string.lainnya_status_mati),
            stringResource(if (betaUpdate) R.string.lainnya_status_nyala else R.string.lainnya_status_mati),
        )
    }
    LainnyaBaris(R.drawable.ic_refresh, stringResource(R.string.update_section_title), ringkas, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        UpdateSwitchRow(R.string.update_opt_auto, autoUpdate) {
            autoUpdate = it
            Prefs.setUpdateAuto(ctx, it)
        }
        Text(
            text = stringResource(R.string.update_opt_auto_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UpdateSwitchRow(R.string.update_opt_beta, betaUpdate) {
            betaUpdate = it
            Prefs.setUpdateBeta(ctx, it)
        }
        OutlinedButton(onClick = onCheckUpdate, enabled = !checkingUpdate) {
            Text(stringResource(if (checkingUpdate) R.string.update_checking else R.string.update_check_btn))
        }
    }
}

/** Baris akun: status ringkas + tombol inline; ketuk baris untuk keterangan lengkapnya. */
@Composable
private fun AccountCard(
    title: Int,
    rincian: Int,
    loggedIn: Boolean,
    status: Int? = null,
    buttonText: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    var terbuka by rememberSaveable { mutableStateOf(false) }
    LainnyaBaris(
        icon = R.drawable.ic_account_circle,
        title = stringResource(title),
        desc = stringResource(status ?: if (loggedIn) R.string.account_status_in else R.string.account_status_out),
        onClick = { terbuka = !terbuka },
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.padding(start = 8.dp)) {
            Text(stringResource(buttonText))
        }
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(rincian),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * v0.35.52: penanda jenis riwayat (ikon + label), supaya riwayat zip dan riwayat folder tidak tertukar.
 * v0.35.61: [name] = nama folder tujuan atau nama zip, tampil sesudah label (\"FOLDER · Tara\"); kosong = label saja.
 */
@Composable
internal fun SessionKind(folder: Boolean, name: String = "") {
    val color = MaterialTheme.colorScheme.primary
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(if (folder) R.drawable.ic_folder else R.drawable.ic_archive),
            contentDescription = stringResource(if (folder) R.string.data_session_kind_folder else R.string.data_session_kind_zip),
            tint = color,
            modifier = Modifier.size(18.dp),
        )
        if (name.isNotBlank()) Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
internal fun Section(pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Column(
            modifier = Modifier.padding(pad),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** v0.36.45: satu baris tautan: ikon di kiri, judul + keterangan, penanda "buka di luar app" di kanan; seluruh baris bisa diketuk. */
@Composable
private fun LinkRow(
    @androidx.annotation.DrawableRes icon: Int,
    @androidx.annotation.StringRes title: Int,
    @androidx.annotation.StringRes desc: Int,
    onClick: () -> Unit,
) {
    LainnyaBaris(icon, stringResource(title), stringResource(desc), onClick, Modifier.padding(horizontal = 16.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_open_in_new),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(start = 8.dp).size(20.dp),
        )
    }
}

/** Satu baris saklar untuk opsi pembaruan. */
@Composable
private fun UpdateSwitchRow(@androidx.annotation.StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * v0.35.111: saklar gelembung tempel link. Menyalakannya meminta izin "Tampil di atas app lain" (layar sistem); setelah
 * kembali dari sana, gelembung otomatis menyala kalau izinnya diberikan. Mematikan lewat notifikasi ikut tercermin di sini.
 */
@Composable
private fun BubbleSection() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.bubbleOn(ctx) && Settings.canDrawOverlays(ctx)) }
    var waiting by remember { mutableStateOf(false) } // layar izin sudah dibuka, menunggu user kembali
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waiting) {
            waiting = false
            if (Settings.canDrawOverlays(ctx)) {
                Prefs.setBubbleOn(ctx, true)
                BubbleService.start(ctx)
            }
        }
        on = Prefs.bubbleOn(ctx) && Settings.canDrawOverlays(ctx)
    }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val atur: (Boolean) -> Unit = { want ->
        if (!want) {
            Prefs.setBubbleOn(ctx, false)
            on = false
            BubbleService.stop(ctx)
        } else if (Settings.canDrawOverlays(ctx)) {
            Prefs.setBubbleOn(ctx, true)
            on = true
            BubbleService.start(ctx)
        } else {
            waiting = true
            GlassToast.makeText(ctx, R.string.bubble_need_perm, Toast.LENGTH_LONG).show()
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
            } catch (e: Exception) {
                waiting = false
                GlassToast.makeText(ctx, R.string.bubble_perm_fail, Toast.LENGTH_LONG).show()
            }
        }
    }
    LainnyaBaris(
        icon = R.drawable.ic_chat_bubble,
        title = stringResource(R.string.bubble_title),
        desc = stringResource(if (on) R.string.lainnya_nyala else R.string.lainnya_mati),
        onClick = { atur(!on) },
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Switch(checked = on, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp))
        IconButton(onClick = { terbuka = !terbuka }) { LainnyaPanah(terbuka) }
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.bubble_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** v0.36.128: jadwal unduh. Jam mulai dan selesai dipilih lewat dialog jam bawaan sistem (tanpa library). */
@Composable
private fun ScheduleSection() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.scheduleOn(ctx)) }
    var start by remember { mutableIntStateOf(Prefs.scheduleStart(ctx)) }
    var end by remember { mutableIntStateOf(Prefs.scheduleEnd(ctx)) }
    fun pick(current: Int, onPicked: (Int) -> Unit) {
        android.app.TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, current / 60, current % 60, true).show()
    }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val atur: (Boolean) -> Unit = {
        on = it
        Prefs.setScheduleOn(ctx, it)
        DownloadService.pokeSchedule()
    }
    val ringkas = when {
        !on -> stringResource(R.string.lainnya_mati)
        start == end -> stringResource(R.string.sched_ringkas_selalu)
        else -> ScheduleGate.fmt(start) + "\u2013" + ScheduleGate.fmt(end)
    }
    LainnyaBaris(R.drawable.ic_schedule, stringResource(R.string.sched_title), ringkas, { atur(!on) }, Modifier.padding(horizontal = 16.dp)) {
        Switch(checked = on, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp))
        IconButton(onClick = { terbuka = !terbuka }) { LainnyaPanah(terbuka) }
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.sched_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (on) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    pick(start) {
                        start = it
                        Prefs.setScheduleWindow(ctx, start, end)
                        DownloadService.pokeSchedule()
                    }
                }) { Text(stringResource(R.string.sched_from, ScheduleGate.fmt(start))) }
                OutlinedButton(onClick = {
                    pick(end) {
                        end = it
                        Prefs.setScheduleWindow(ctx, start, end)
                        DownloadService.pokeSchedule()
                    }
                }) { Text(stringResource(R.string.sched_to, ScheduleGate.fmt(end))) }
            }
            if (start == end) {
                Text(
                    text = stringResource(R.string.sched_always),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** v0.36.127: jeda unduhan otomatis saat baterai rendah dan tidak dicas (batas dipilih lewat chip). */
@Composable
private fun LowBatterySection() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(Prefs.lowBatteryPause(ctx)) }
    var pct by remember { mutableIntStateOf(Prefs.lowBatteryPercent(ctx)) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val atur: (Boolean) -> Unit = {
        on = it
        Prefs.setLowBatteryPause(ctx, it)
    }
    val ringkas = if (on) stringResource(R.string.lowbatt_ringkas, pct) else stringResource(R.string.lainnya_mati)
    LainnyaBaris(R.drawable.ic_battery, stringResource(R.string.lowbatt_title), ringkas, { atur(!on) }, Modifier.padding(horizontal = 16.dp)) {
        Switch(checked = on, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp))
        IconButton(onClick = { terbuka = !terbuka }) { LainnyaPanah(terbuka) }
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.lowbatt_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (on) {
            ChipRow(options = Prefs.LOW_BATT_CHOICES, selected = pct, label = { stringResource(R.string.lowbatt_pct_fmt, it) }) {
                pct = it
                Prefs.setLowBatteryPercent(ctx, it)
            }
        }
    }
}

/**
 * v0.35.108: resolusi Streaming HLS (menu ▶ di Beranda). Akun gratis TeraBox biasanya dikunci di 480p; di sini resolusi yang
 * diminta bisa dinaikkan untuk mengetes apa yang diberi server. Turun otomatis mati = mode ketat: ditolak = pesan galat.
 */
@Composable
private fun HlsSection() {
    val ctx = LocalContext.current
    var q by remember { mutableIntStateOf(Prefs.hlsQuality(ctx)) }
    var fallback by remember { mutableStateOf(Prefs.hlsFallback(ctx)) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val ringkas = stringResource(R.string.hls_q_fmt, q) + " \u00b7 " +
        stringResource(if (fallback) R.string.hls_ringkas_turun else R.string.hls_ringkas_ketat)
    LainnyaBaris(R.drawable.ic_play_arrow, stringResource(R.string.hls_title), ringkas, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.hls_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChipRow(options = Prefs.HLS_QUALITY_CHOICES, selected = q, label = { stringResource(R.string.hls_q_fmt, it) }) {
            q = it
            Prefs.setHlsQuality(ctx, it)
        }
        UpdateSwitchRow(R.string.hls_fallback, fallback) {
            fallback = it
            Prefs.setHlsFallback(ctx, it)
        }
        Text(
            text = stringResource(R.string.hls_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * v0.35.93 (Paralel Drive, P4): pengaturan mode unduh. Hanya tampil kalau ada sumber yang mengizinkan lebih dari satu
 * koneksi per file ([Extractors.maxParallel]); TeraBox satu koneksi kecuali opt-in "paralel TeraBox" menyala. Perubahan berlaku mulai file berikutnya.
 */
@Composable
private fun ModeUnduhSection() {
    val ctx = LocalContext.current
    val maxConn = remember { Extractors(ctx).maxParallel }
    if (maxConn <= 1) return
    var on by remember { mutableStateOf(Prefs.parallelOn(ctx)) }
    var count by remember { mutableIntStateOf(Prefs.parallelCount(ctx).coerceAtMost(maxConn)) }
    var chunk by remember { mutableIntStateOf(Prefs.parallelChunkMb(ctx)) }
    var rate by remember { mutableIntStateOf(Prefs.parallelRateMb(ctx)) }
    var teraOn by remember { mutableStateOf(Prefs.teraParallel(ctx)) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    // state dan scope Tes laju dipegang di sini: menutup rincian tidak membuang hasil atau menghentikan tes
    val tes = remember { TesLaju(Prefs.speedTestLink(ctx)) }
    val scope = rememberCoroutineScope()
    // ringkasan hidup: angka efektif dari semua setelan di bawah (dan jumlah file sekaligus dari browser mini)
    val lanes = DirectLanes.chosen(ctx)
    val perFile = if (on) count else 1
    val teraConn = if (on && teraOn) minOf(count, 6) else 1
    val ringkas = stringResource(R.string.parallel_ringkas, lanes, perFile) +
        (if (teraConn > 1) stringResource(R.string.parallel_ringkas_tera) else "") +
        (if (tes.running) stringResource(R.string.parallel_ringkas_tes) else "")
    LainnyaBaris(R.drawable.ic_download, stringResource(R.string.parallel_title), ringkas, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) {
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(R.string.parallel_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ChipRow(
            options = listOf(0, 1),
            selected = if (on) 1 else 0,
            label = { stringResource(if (it == 1) R.string.parallel_mode_multi else R.string.parallel_mode_single) },
        ) {
            on = it == 1
            Prefs.setParallelOn(ctx, on)
        }
        if (!on) {
            Text(
                text = stringResource(R.string.parallel_off_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (on) {
            for (id in listOf(R.string.parallel_how_file, R.string.parallel_how_hls, R.string.parallel_how_resume)) {
                Text(
                    text = stringResource(id),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(text = stringResource(R.string.parallel_conn_label), style = MaterialTheme.typography.labelLarge)
            ChipRow(options = (listOf(2, 3, 4, 6, 8, 12, 16, 24, 32) + count).distinct().filter { it <= maxConn }.sorted(), selected = count, label = { it.toString() }) {
                count = it
                Prefs.setParallelCount(ctx, it)
            }
            Text(
                text = stringResource(R.string.parallel_conn_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = stringResource(R.string.parallel_chunk_label), style = MaterialTheme.typography.labelLarge)
            ChipRow(
                options = Prefs.PARALLEL_CHUNK_CHOICES,
                selected = chunk,
                label = { stringResource(R.string.parallel_mb_fmt, it) },
            ) {
                chunk = it
                Prefs.setParallelChunkMb(ctx, it)
            }
            Text(
                text = stringResource(R.string.parallel_chunk_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(text = stringResource(R.string.parallel_rate_label), style = MaterialTheme.typography.labelLarge)
            ChipRow(
                options = Prefs.PARALLEL_RATE_CHOICES,
                selected = rate,
                label = { if (it == 0) stringResource(R.string.parallel_rate_none) else stringResource(R.string.parallel_rate_fmt, it) },
            ) {
                rate = it
                Prefs.setParallelRateMb(ctx, it)
            }
            Text(
                text = stringResource(R.string.parallel_rate_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.parallel_warn),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        UpdateSwitchRow(R.string.tera_parallel_switch, teraOn) {
            teraOn = it
            Prefs.setTeraParallel(ctx, it)
            ParallelCooldown.clear(TeraBoxSource.id)
        }
        Text(
            text = stringResource(R.string.tera_parallel_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = stringResource(R.string.parallel_summary_title), style = MaterialTheme.typography.labelLarge)
        Text(
            text = stringResource(R.string.parallel_summary, lanes, perFile, lanes * perFile, perFile, teraConn),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SpeedTestBlock(tes, scope, conns = count, chunkMb = chunk)
    }
    LainnyaGaris()
}

/**
 * v0.35.94 (Paralel Drive, P5): tombol Tes laju di bawah pengaturan Mode unduh. Memakai jumlah koneksi dan ukuran
 * potongan yang terpilih (walau mode paralel belum menyala), dan file Drive dari link yang ditempel user.
 */
@Composable
private fun ColumnScope.SpeedTestBlock(tes: TesLaju, scope: CoroutineScope, conns: Int, chunkMb: Int) {
    val ctx = LocalContext.current
    Text(text = stringResource(R.string.speedtest_title), style = MaterialTheme.typography.titleSmall)
    Text(
        text = stringResource(R.string.speedtest_hint, conns),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = tes.link,
        onValueChange = { tes.link = it },
        label = { Text(stringResource(R.string.speedtest_link_label)) },
        singleLine = true,
        enabled = !tes.running,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            enabled = !tes.running && tes.link.isNotBlank(),
            onClick = {
                val url = tes.link.trim()
                Prefs.setSpeedTestLink(ctx, url)
                tes.result = null
                tes.error = null
                tes.running = true
                tes.job = scope.launch {
                    try {
                        val ex = Extractors(ctx).forUrl(url)
                        if (ex == null || ex.maxConnections <= 1) {
                            tes.error = ctx.getString(R.string.speedtest_err_not_drive)
                        } else {
                            tes.result = SpeedTest.run(ctx, ex, url, conns, chunkMb) { tes.phase = it }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        tes.error = ctx.getString(R.string.speedtest_err, e.message.orEmpty().ifBlank { e.javaClass.simpleName })
                    } finally {
                        tes.running = false
                        tes.phase = null
                    }
                }
            },
        ) { Text(stringResource(R.string.speedtest_run)) }
        if (tes.running) {
            TextButton(onClick = { tes.job?.cancel() }) { Text(stringResource(R.string.speedtest_cancel)) }
        }
    }
    if (tes.running) {
        val label = when (tes.phase) {
            SpeedTest.Phase.SINGLE -> stringResource(R.string.speedtest_phase_single)
            SpeedTest.Phase.PARALLEL_H2 -> stringResource(R.string.speedtest_phase_parallel_h2, conns)
            SpeedTest.Phase.PARALLEL_H1 -> stringResource(R.string.speedtest_phase_parallel_h1, conns)
            SpeedTest.Phase.SINGLE_AGAIN -> stringResource(R.string.speedtest_phase_single_again)
            else -> stringResource(R.string.speedtest_phase_list)
        }
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
    tes.error?.let {
        Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    tes.result?.let { r ->
        Text(text = stringResource(R.string.speedtest_res_single, formatSize(r.singleAvg) + "/s"), style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (r.h2Bps > 0) {
                stringResource(R.string.speedtest_res_h2, r.conns, formatSize(r.h2Bps) + "/s", r.h2Ratio)
            } else {
                stringResource(R.string.speedtest_res_h2_fail, r.conns, r.h2Failure)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = if (r.h1Bps > 0) {
                stringResource(R.string.speedtest_res_h1, r.conns, formatSize(r.h1Bps) + "/s", r.h1Ratio)
            } else {
                stringResource(R.string.speedtest_res_h1_fail, r.conns, r.h1Failure)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(
                when (r.verdict) {
                    SpeedTest.Verdict.FASTER -> R.string.speedtest_verdict_faster
                    SpeedTest.Verdict.H1_ONLY -> R.string.speedtest_verdict_h1_only
                    SpeedTest.Verdict.SAME -> R.string.speedtest_verdict_same
                    SpeedTest.Verdict.SLOWER -> R.string.speedtest_verdict_slower
                    SpeedTest.Verdict.FAILED -> R.string.speedtest_verdict_failed
                },
            ),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (r.noisy) Text(text = stringResource(R.string.speedtest_noisy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (r.singleBps.size == 1) Text(text = stringResource(R.string.speedtest_single_only), style = MaterialTheme.typography.bodySmall)
        Text(
            text = stringResource(R.string.speedtest_res_meta, formatSize(r.sampleBytes), r.chunkMb, r.protocol.ifEmpty { "?" }),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.speedtest_caveat),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** v0.36.481: state Tes laju, hidup selama seksi Mode unduh (bukan selama rinciannya terbuka). */
private class TesLaju(linkAwal: String) {
    var link by mutableStateOf(linkAwal)
    var running by mutableStateOf(false)
    var phase by mutableStateOf<SpeedTest.Phase?>(null)
    var result by mutableStateOf<SpeedTest.Result?>(null)
    var error by mutableStateOf<String?>(null)
    var job by mutableStateOf<Job?>(null)
}

/** Baris chip pilihan tunggal; bisa digeser ke samping kalau layar sempit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChipRow(
    options: List<Int>,
    selected: Int,
    label: @Composable (Int) -> String,
    onPick: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (o in options) {
            FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(label(o)) })
        }
    }
}

/** v0.36.66: (teks, milidetik) saat proses ini mulai dan saat APK terpasang terakhir dipasang/diperbarui. */
private fun processAndInstallTimes(ctx: android.content.Context): Pair<Pair<String, Long>, Pair<String, Long>> {
    val fmt = java.text.SimpleDateFormat("d MMM HH:mm:ss", ctx.resources.configuration.locales[0])
    fun pair(ms: Long) = (if (ms > 0L) fmt.format(java.util.Date(ms)) else "?") to ms
    val proc = try {
        val ago = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
        System.currentTimeMillis() - ago
    } catch (_: Exception) {
        0L
    }
    val apk = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
    } catch (_: Exception) {
        0L
    }
    return pair(proc) to pair(apk)
}

/** v0.36.449: Bungkus sedang jadi aplikasi browser default? Probe link http biasa: tanpa pilihan default, yang menjawab pemilih sistem, bukan kita. */
private fun isDefaultBrowser(ctx: Context): Boolean {
    val probe = Intent(Intent.ACTION_VIEW, Uri.parse("http://www.example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
    val hit = ctx.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
    return hit?.activityInfo?.packageName == ctx.packageName
}

/** Android 10+: dialog peran browser dari sistem; sebelumnya (atau kalau perannya tidak tersedia) layar Aplikasi default. */
private fun defaultBrowserIntent(ctx: Context): Intent {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val rm = ctx.getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            return rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
        }
    }
    return Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
}

/** v0.36.449: jadikan Bungkus browser default (link dari app lain terbuka di browser mini). Status dibaca ulang tiap kembali ke layar ini. */
@Composable
private fun DefaultBrowserSection() {
    val ctx = LocalContext.current
    var isDefault by remember { mutableStateOf(isDefaultBrowser(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { isDefault = isDefaultBrowser(ctx) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isDefault = isDefaultBrowser(ctx) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    LainnyaBaris(
        R.drawable.ic_browser,
        stringResource(R.string.defbrowser_title),
        stringResource(if (isDefault) R.string.defbrowser_ringkas_ya else R.string.defbrowser_ringkas_belum),
        { terbuka = !terbuka },
        Modifier.padding(horizontal = 16.dp),
    ) {
        if (!isDefault) {
            OutlinedButton(
                onClick = {
                    try {
                        launcher.launch(defaultBrowserIntent(ctx))
                    } catch (_: Exception) {
                        GlassToast.makeText(ctx, R.string.defbrowser_fail, Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.padding(start = 8.dp),
            ) { Text(stringResource(R.string.defbrowser_btn_singkat)) }
        }
        LainnyaPanah(terbuka)
    }
    LainnyaRincian(terbuka) {
        Text(
            text = stringResource(if (isDefault) R.string.defbrowser_on else R.string.defbrowser_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** v0.36.834: DNS unduhan (DoH), hanya klien unduhan; browser WebView tidak ikut. */
@Composable
private fun DnsUnduhanSection() {
    val ctx = LocalContext.current
    var pilihan by remember { mutableStateOf(Prefs.downloadDns(ctx)) }
    var custom by remember { mutableStateOf(DownloadDns.customUrl) }
    var terbuka by rememberSaveable { mutableStateOf(false) }
    val nama = mapOf("system" to "Sistem", "cloudflare" to "Cloudflare", "google" to "Google", "quad9" to "Quad9", "adguard" to "AdGuard (blokir iklan)", "nextdns" to "NextDNS (publik)", "custom" to "Lainnya")
    LainnyaBaris(R.drawable.ic_download, stringResource(R.string.dns_dl_title), nama[pilihan] ?: pilihan, { terbuka = !terbuka }, Modifier.padding(horizontal = 16.dp)) { LainnyaPanah(terbuka) }
    LainnyaRincian(terbuka) {
        Text(text = stringResource(R.string.dns_dl_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val ids = nama.keys.toList()
        ChipRow(options = ids.indices.toList(), selected = ids.indexOf(pilihan).coerceAtLeast(0), label = { nama[ids[it]] ?: ids[it] }) {
            pilihan = ids[it]
            if (pilihan != "custom") Prefs.setDownloadDns(ctx, pilihan)
        }
        if (pilihan == "custom") {
            OutlinedTextField(value = custom, onValueChange = { custom = it }, label = { Text(stringResource(R.string.dns_dl_custom)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = {
                if (DownloadDns.validCustom(custom)) Prefs.setDownloadDns(ctx, "custom", custom)
                else Toast.makeText(ctx, R.string.dns_dl_custom_invalid, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.dns_dl_apply)) }
        }
    }
}
