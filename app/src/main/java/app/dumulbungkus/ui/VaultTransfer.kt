package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.vault.MasterPolicy
import app.dumulbungkus.vault.SecretChars
import app.dumulbungkus.vault.TransferFiles
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vault.VaultCsv
import app.dumulbungkus.vault.VaultEntry
import app.dumulbungkus.vault.VaultExport
import app.dumulbungkus.vault.VaultFormatException
import app.dumulbungkus.vault.VaultMerge
import app.dumulbungkus.vault.VaultSearch
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.SafPerms
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.399 (password manager, batch 4b): UI ekspor/impor terenkripsi di atas inti batch 4a ([VaultExport], [VaultMerge],
 * [Vault.export], [Vault.previewImport], [Vault.importEntries]). Tidak ada dialog buka-kunci kedua: layar ini hanya bisa dibuka dari
 * layar vault yang sudah terbuka, dan semua operasi lewat sesi [Vault] yang sama.
 *
 * Aturan yang dijaga (dikunci [app.dumulbungkus.ui.VaultUiBoundaryTest]):
 * - Ekspor: kata sandi ekspor minimal [VaultExport.MIN_PASSWORD], diulang dua kali, dan DIPERINGATKAN kalau sama dengan kata sandi utama
 *   ([Vault.masterMatches], user boleh tetap lanjut). Iterasi tidak pernah dioper dari UI: [Vault.export] memakai bawaan vault (600 ribu).
 *   Berkas disegel SEBELUM pemilih SAF dibuka, jadi kunci otomatis yang jatuh saat pemilih terbuka tidak membatalkan ekspor yang sudah
 *   jalan (isinya sudah terenkripsi kata sandi ekspor; yang tertahan di memori hanya cipherteks). Tidak ada ekspor polos.
 * - Impor: berkas dibaca dengan batas [VaultExport.MAX_FILE_BYTES] dan divalidasi struktur ([VaultExport.parse], tanpa PBKDF2) sebelum
 *   minta kata sandi. Kata sandi salah / berkas diubah = galat bersih, vault tidak tersentuh. Pratinjau menampilkan jumlah baru / sama /
 *   bentrok, bentrok diputuskan user per entri (bawaan: punyaku dipertahankan), kata sandi TIDAK ditampilkan (hanya "kata sandi beda").
 *   Hasil impor tidak pernah ditulis ke log. Impor dan ekspor berjalan dalam satu simpan atomik milik inti.
 * v0.36.404 (sisipan impor CSV): berkas bukan `.dbvx` dicoba dikenali CSV password Brave/Chrome ([VaultCsv]), langsung pratinjau
 * yang sama tanpa tahap kata sandi; peringatan hapus CSV polos di pratinjau + ringkasan. Ekspor CSV tidak pernah dibuat.
 * - Semua kata sandi lewat [SecretChars.use] (salinan CharArray ditimpa nol); semua dialog memakai [SecureDialog]; operasi PBKDF2 di
 *   Dispatchers.IO; tahap impor (isi hasil dekripsi) dibuang begitu vault terkunci atau layar ditutup ([clearImport]).
 */
internal class VaultTransfer(
    private val ctx: Context,
    private val vault: Vault,
    private val scope: CoroutineScope,
) {
    sealed interface Stage {
        /** Berkas sudah dibaca dan lolos pemeriksaan struktur; menunggu kata sandi ekspornya. */
        class Password(val bytes: ByteArray) : Stage

        /** Berkas terbuka: [entries] hasil dekripsi dan [plan] terhadap isi vault sekarang. */
        class Preview(val entries: List<VaultEntry>, val plan: VaultMerge.Plan, val csvSkipped: Int? = null) : Stage
    }

    enum class ExportOutcome { Launched, SameAsMaster, Locked, TooShort, TooBig, Unsupported }

    var stage by mutableStateOf<Stage?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    // dipasang ulang tiap rekomposisi oleh rememberVaultTransfer
    var setBusy: (Boolean) -> Unit = {}
    var onLocked: () -> Unit = {}
    var onImported: () -> Unit = {}
    var launchCreate: (String) -> Unit = {}
    var launchOpen: () -> Unit = {}

    @Volatile private var pendingExport: ByteArray? = null

    private class Sealed(val bytes: ByteArray?, val outcome: ExportOutcome)

    private sealed interface Picked {
        class Ok(val bytes: ByteArray) : Picked

        class Csv(val result: VaultCsv.Result) : Picked

        class Fail(val message: String) : Picked
    }

    /** Buang semua yang berasal dari berkas impor (dipanggil saat layar ditutup, dibatalkan, selesai, atau vault terkunci). */
    fun clearImport() {
        stage = null
        error = null
    }

    fun startImport() {
        error = null
        launchOpen()
    }

    /**
     * Segel vault dengan [pass] lalu buka pemilih berkas. [done] dipanggil di thread UI dengan hasilnya. [allowSame] = user sudah
     * melihat peringatan "sama dengan kata sandi utama" dan tetap lanjut.
     */
    fun export(pass: String, allowSame: Boolean, done: (ExportOutcome) -> Unit) {
        scope.launch {
            setBusy(true)
            val outcome = try {
                val r = withContext(Dispatchers.IO) { seal(pass, allowSame) }
                val bytes = r.bytes
                if (bytes != null) {
                    pendingExport = bytes
                    launchCreate(TransferFiles.fileName(System.currentTimeMillis()))
                    ExportOutcome.Launched
                } else {
                    r.outcome
                }
            } finally {
                setBusy(false)
            }
            if (outcome == ExportOutcome.Locked) onLocked()
            done(outcome)
        }
    }

    private fun seal(pass: String, allowSame: Boolean): Sealed = SecretChars.use(pass) { chars ->
        if (!allowSame && vault.masterMatches(chars) == true) {
            Sealed(null, ExportOutcome.SameAsMaster)
        } else {
            when (val r = vault.export(chars)) {
                is Vault.ExportResult.Ok -> Sealed(r.file, ExportOutcome.Launched)
                Vault.ExportResult.Locked -> Sealed(null, ExportOutcome.Locked)
                Vault.ExportResult.TooShort -> Sealed(null, ExportOutcome.TooShort)
                Vault.ExportResult.TooBig -> Sealed(null, ExportOutcome.TooBig)
                Vault.ExportResult.Unsupported -> Sealed(null, ExportOutcome.Unsupported)
            }
        }
    }

    /** Hasil pemilih "buat berkas": tulis cipherteks yang sudah disegel. Dibatalkan / proses sempat mati = tidak ada yang ditulis. */
    fun onCreated(uri: Uri?) {
        val bytes = pendingExport
        pendingExport = null
        if (uri == null) return
        if (bytes == null) {
            // v0.36.629: proses mati selagi pemilih terbuka = cipherteks hilang; berkas .dbvx kosong
            // buatan pemilih dibuang dan user diberi tahu, bukan diam
            scope.launch(Dispatchers.IO) {
                if (SafPerms.discardIfEmpty(ctx, uri)) SafFinal.removed(ctx, uri)
            }
            toast(ctx.getString(R.string.picker_state_lost))
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val out = ctx.contentResolver.openOutputStream(uri, "wt")
                    if (out == null) false else out.use { it.write(bytes); true }
                } catch (e: Exception) {
                    false
                }
            }
            toast(ctx.getString(if (ok) R.string.vault_xfer_export_done else R.string.vault_xfer_export_fail))
        }
    }

    /** Hasil pemilih "buka berkas": baca, batasi ukuran, periksa struktur; lolos = minta kata sandi ekspornya. */
    fun onOpened(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            setBusy(true)
            val picked = try {
                withContext(Dispatchers.IO) { read(uri) }
            } finally {
                setBusy(false)
            }
            when (picked) {
                is Picked.Ok -> {
                    error = null
                    stage = Stage.Password(picked.bytes)
                }
                is Picked.Csv -> {
                    val plan = withContext(Dispatchers.IO) { vault.previewImport(picked.result.entries) }
                    if (plan == null) onLocked() else {
                        error = null
                        stage = Stage.Preview(picked.result.entries, plan, picked.result.skipped)
                    }
                }
                is Picked.Fail -> toast(picked.message)
            }
        }
    }

    private fun read(uri: Uri): Picked {
        val bytes: ByteArray? = try {
            val input = ctx.contentResolver.openInputStream(uri)
                ?: return Picked.Fail(ctx.getString(R.string.vault_xfer_err_unreadable))
            input.use { TransferFiles.readLimited(it) }
        } catch (e: Exception) {
            return Picked.Fail(ctx.getString(R.string.vault_xfer_err_unreadable))
        }
        if (bytes == null) return Picked.Fail(ctx.getString(R.string.vault_xfer_err_toobig_file))
        try {
            VaultExport.parse(bytes)
        } catch (e: VaultFormatException) {
            val csv = VaultCsv.parse(bytes, System.currentTimeMillis())
                ?: return Picked.Fail(ctx.getString(R.string.vault_xfer_err_invalid, e.message ?: ""))
            return Picked.Csv(csv)
        }
        return Picked.Ok(bytes)
    }

    /** Buka berkas terpilih dengan [pass]. [done] dipanggil dengan pesan galat (kata sandi salah dsb.) atau null kalau pratinjau siap. */
    fun openImport(pass: String, done: (String?) -> Unit) {
        val s = stage as? Stage.Password ?: return
        scope.launch {
            setBusy(true)
            var msg: String? = null
            try {
                val r = withContext(Dispatchers.IO) { SecretChars.use(pass) { VaultExport.open(s.bytes, it) } }
                when (r) {
                    is VaultExport.OpenResult.Ok -> {
                        val plan = withContext(Dispatchers.IO) { vault.previewImport(r.entries) }
                        if (plan == null) onLocked() else stage = Stage.Preview(r.entries, plan)
                    }
                    VaultExport.OpenResult.WrongPasswordOrChanged -> msg = ctx.getString(R.string.vault_xfer_err_wrong)
                    is VaultExport.OpenResult.Malformed -> msg = ctx.getString(R.string.vault_xfer_err_bad)
                    VaultExport.OpenResult.Unsupported -> msg = ctx.getString(R.string.vault_err_unsupported)
                }
            } finally {
                setBusy(false)
            }
            done(msg)
        }
    }

    /** Terapkan impor dengan pilihan user ([choices] berkunci id entri impor; yang tidak dipilih = punyaku dipertahankan). */
    fun applyImport(choices: Map<String, VaultMerge.Resolution>) {
        val s = stage as? Stage.Preview ?: return
        val picked = choices.toMap()
        scope.launch {
            setBusy(true)
            try {
                val r = withContext(Dispatchers.IO) { vault.importEntries(s.entries, picked) }
                when (r) {
                    is Vault.ImportResult.Done -> {
                        toast(summary(r) + (if (r.mirrorFailed) "\n" + ctx.getString(R.string.vault_mirror_failed) else "") + (if (s.csvSkipped != null) "\n" + ctx.getString(R.string.vault_csv_warn) else ""))
                        clearImport()
                        onImported()
                    }
                    Vault.ImportResult.Locked -> onLocked()
                    is Vault.ImportResult.Invalid -> error = ctx.getString(R.string.vault_xfer_err_import, r.reason)
                    Vault.ImportResult.TooMany -> error = ctx.getString(R.string.vault_xfer_err_many)
                    Vault.ImportResult.WriteFailed -> error = ctx.getString(R.string.vault_err_write)
                }
            } finally {
                setBusy(false)
            }
        }
    }

    private fun summary(r: Vault.ImportResult.Done): String =
        if (r.added + r.replaced + r.keptBoth == 0) {
            ctx.getString(R.string.vault_xfer_imported_none)
        } else {
            ctx.getString(R.string.vault_xfer_imported, r.added, r.replaced, r.keptBoth, r.keptMine, r.identical)
        }

    private fun toast(text: String) {
        GlassToast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    }
}

/**
 * Pasang [VaultTransfer] beserta dua pemilih SAF. Dipanggil di akar layar vault (bukan di halaman ekspor/impor) supaya hasil pemilih
 * tetap sampai walau halamannya sudah tertutup, mis. kunci otomatis jatuh saat pemilih berkas masih terbuka.
 */
@Composable
internal fun rememberVaultTransfer(
    vault: Vault,
    scope: CoroutineScope,
    setBusy: (Boolean) -> Unit,
    onLocked: () -> Unit,
    onImported: () -> Unit,
): VaultTransfer {
    val app = LocalContext.current.applicationContext
    val t = remember(vault) { VaultTransfer(app, vault, scope) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(TransferFiles.MIME)) { uri -> t.onCreated(uri) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> t.onOpened(uri) }
    SideEffect {
        t.setBusy = setBusy
        t.onLocked = onLocked
        t.onImported = onImported
        t.launchCreate = { name -> create.launch(name) }
        t.launchOpen = { open.launch(arrayOf(TransferFiles.OPEN_ANY)) }
    }
    return t
}

@Composable
internal fun TransferScreen(
    transfer: VaultTransfer,
    entryCount: Int,
    busy: Boolean,
    onActivity: () -> Unit,
    onBack: () -> Unit,
) {
    var askExport by remember { mutableStateOf(false) }
    val s = transfer.stage
    if (s is VaultTransfer.Stage.Preview) {
        PreviewScreen(transfer, s, busy, onActivity)
        return
    }
    ScreenColumn {
        TitleRow(R.string.vault_xfer_title, onBack)
        Section {
            Text(text = stringResource(R.string.vault_xfer_export_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.vault_xfer_export_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (entryCount == 0) {
                Text(
                    text = stringResource(R.string.vault_xfer_export_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { askExport = true }, enabled = !busy && entryCount > 0, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vault_xfer_export_button))
            }
        }
        Section {
            Text(text = stringResource(R.string.vault_xfer_import_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.vault_xfer_import_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { transfer.startImport() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vault_xfer_import_button))
            }
        }
        transfer.error?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    }
    if (askExport) {
        ExportDialog(transfer, busy, onActivity) { askExport = false }
    }
    if (s is VaultTransfer.Stage.Password) {
        ImportPasswordDialog(transfer, busy, onActivity)
    }
}

private fun strengthRes(s: MasterPolicy.Strength): Int = when (s) {
    MasterPolicy.Strength.TooShort -> R.string.vault_strength_short
    MasterPolicy.Strength.Weak -> R.string.vault_strength_weak
    MasterPolicy.Strength.Good -> R.string.vault_strength_good
    MasterPolicy.Strength.Strong -> R.string.vault_strength_strong
}

@Composable
private fun ExportDialog(transfer: VaultTransfer, busy: Boolean, onActivity: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var same by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val strength = remember(p1) { SecretChars.use(p1) { MasterPolicy.strength(it) } }
    val mismatch = p2.isNotEmpty() && p1 != p2
    val ready = !busy && strength != MasterPolicy.Strength.TooShort && p1 == p2
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = SecureDialog,
        title = { Text(stringResource(R.string.vault_xfer_pass_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text = stringResource(R.string.vault_xfer_pass_msg, VaultExport.MIN_PASSWORD), style = MaterialTheme.typography.bodyMedium)
                SecretField(
                    value = p1,
                    onValueChange = { p1 = it; same = false; err = null; onActivity() },
                    label = R.string.vault_xfer_pass_label,
                    isError = p1.isNotEmpty() && strength == MasterPolicy.Strength.TooShort,
                )
                Text(
                    text = stringResource(strengthRes(strength), VaultExport.MIN_PASSWORD),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SecretField(
                    value = p2,
                    onValueChange = { p2 = it; same = false; err = null; onActivity() },
                    label = R.string.vault_xfer_pass_again,
                    isError = mismatch,
                    imeAction = ImeAction.Done,
                )
                if (mismatch) {
                    Text(text = stringResource(R.string.vault_err_mismatch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(text = stringResource(R.string.vault_xfer_pass_warn), style = MaterialTheme.typography.bodySmall)
                if (same) {
                    Text(text = stringResource(R.string.vault_xfer_same_warn), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                err?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    err = null
                    transfer.export(p1, same) { outcome ->
                        when (outcome) {
                            VaultTransfer.ExportOutcome.Launched, VaultTransfer.ExportOutcome.Locked -> onDismiss()
                            VaultTransfer.ExportOutcome.SameAsMaster -> same = true
                            VaultTransfer.ExportOutcome.TooShort -> err = ctx.getString(R.string.vault_xfer_err_short, VaultExport.MIN_PASSWORD)
                            VaultTransfer.ExportOutcome.TooBig -> err = ctx.getString(R.string.vault_xfer_err_toobig)
                            VaultTransfer.ExportOutcome.Unsupported -> err = ctx.getString(R.string.vault_err_unsupported)
                        }
                    }
                },
            ) {
                Text(
                    stringResource(
                        when {
                            busy -> R.string.vault_xfer_exporting
                            same -> R.string.vault_xfer_same_go
                            else -> R.string.vault_xfer_export_go
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        },
    )
}

@Composable
private fun ImportPasswordDialog(transfer: VaultTransfer, busy: Boolean, onActivity: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    fun submit() {
        if (busy || pass.isEmpty()) return
        val p = pass
        pass = "" // kolom dikosongkan segera, sama seperti layar buka-kunci
        err = null
        transfer.openImport(p) { err = it }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) transfer.clearImport() },
        properties = SecureDialog,
        title = { Text(stringResource(R.string.vault_xfer_open_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.vault_xfer_open_msg), style = MaterialTheme.typography.bodyMedium)
                SecretField(
                    value = pass,
                    onValueChange = { pass = it; err = null; onActivity() },
                    label = R.string.vault_xfer_pass_label,
                    imeAction = ImeAction.Done,
                    onDone = { submit() },
                )
                err?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && pass.isNotEmpty(), onClick = { submit() }) {
                Text(stringResource(if (busy) R.string.vault_xfer_opening else R.string.vault_xfer_open_go))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { transfer.clearImport() }) { Text(stringResource(R.string.btn_cancel)) }
        },
    )
}

@Composable
private fun PreviewScreen(transfer: VaultTransfer, s: VaultTransfer.Stage.Preview, busy: Boolean, onActivity: () -> Unit) {
    val fresh = remember(s) { s.plan.fresh.size }
    val same = remember(s) { s.plan.identical.size }
    val conflicts = remember(s) { s.plan.conflicts }
    val choices = remember(s) { mutableStateMapOf<String, VaultMerge.Resolution>() }
    val canApply = !busy && fresh + conflicts.size > 0
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TitleRow(R.string.vault_preview_title, { transfer.clearImport() }) }
        item {
            Section {
                Text(text = stringResource(R.string.vault_preview_total, s.entries.size), style = MaterialTheme.typography.titleMedium)
                Text(text = stringResource(R.string.vault_preview_new, fresh), style = MaterialTheme.typography.bodyMedium)
                Text(text = stringResource(R.string.vault_preview_same, same), style = MaterialTheme.typography.bodyMedium)
                Text(text = stringResource(R.string.vault_preview_conflict, conflicts.size), style = MaterialTheme.typography.bodyMedium)
                if (s.csvSkipped != null) {
                    if (s.csvSkipped > 0) {
                        Text(text = stringResource(R.string.vault_preview_skipped, s.csvSkipped), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(text = stringResource(R.string.vault_csv_warn), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (conflicts.isNotEmpty()) {
            item {
                Section {
                    Text(
                        text = stringResource(R.string.vault_preview_conflict_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(text = stringResource(R.string.vault_preview_all), style = MaterialTheme.typography.titleSmall)
                    ChoiceRow(selected = null) { r ->
                        for (c in conflicts) choices[c.incoming.id] = r
                        onActivity()
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                transfer.error?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                if (fresh + conflicts.size == 0) {
                    Text(
                        text = stringResource(R.string.vault_preview_nothing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(onClick = { transfer.applyImport(choices) }, enabled = canApply, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (busy) R.string.vault_preview_applying else R.string.vault_preview_apply))
                }
                OutlinedButton(onClick = { transfer.clearImport() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        }
        items(conflicts, key = { it.incoming.id }) { c ->
            ConflictCard(c, choices[c.incoming.id] ?: VaultMerge.Resolution.KeepMine) { r ->
                choices[c.incoming.id] = r
                onActivity()
            }
        }
    }
}

/** Tiga tombol pilihan; [selected] null = tidak ada yang disorot (baris "Semua"). */
@Composable
private fun ChoiceRow(selected: VaultMerge.Resolution?, onChoose: (VaultMerge.Resolution) -> Unit) {
    val options = listOf(
        VaultMerge.Resolution.KeepMine to R.string.vault_choice_mine,
        VaultMerge.Resolution.UseImport to R.string.vault_choice_import,
        VaultMerge.Resolution.KeepBoth to R.string.vault_choice_both,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        for ((r, label) in options) {
            val text = stringResource(label)
            if (r == selected) {
                Button(onClick = { onChoose(r) }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.weight(1f)) {
                    Text(text = text, maxLines = 1)
                }
            } else {
                OutlinedButton(onClick = { onChoose(r) }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.weight(1f)) {
                    Text(text = text, maxLines = 1)
                }
            }
        }
    }
}

private fun diffRes(d: TransferFiles.Diff): Int = when (d) {
    TransferFiles.Diff.Title -> R.string.vault_diff_title
    TransferFiles.Diff.Origin -> R.string.vault_diff_origin
    TransferFiles.Diff.Username -> R.string.vault_diff_username
    TransferFiles.Diff.Password -> R.string.vault_diff_password
    TransferFiles.Diff.Notes -> R.string.vault_diff_notes
}

@Composable
private fun ConflictCard(c: VaultMerge.Conflict, choice: VaultMerge.Resolution, onChoose: (VaultMerge.Resolution) -> Unit) {
    val ctx = LocalContext.current
    val diffs = remember(c) { TransferFiles.differences(c).joinToString(", ") { ctx.getString(diffRes(it)) } }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = c.existing.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(c.existing.username, VaultSearch.display(c.existing.origin)).filter { it.isNotEmpty() }.joinToString(" \u00b7 ")
            if (sub.isNotEmpty()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(text = stringResource(R.string.vault_diff, diffs), style = MaterialTheme.typography.bodySmall)
            ChoiceRow(selected = choice, onChoose = onChoose)
        }
    }
}
