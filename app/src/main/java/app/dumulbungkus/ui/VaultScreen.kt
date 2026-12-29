package app.dumulbungkus.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.dumulbungkus.R
import app.dumulbungkus.vault.AutoLock
import app.dumulbungkus.vault.MasterPolicy
import app.dumulbungkus.vault.PasswordGenerator
import app.dumulbungkus.vault.SecretChars
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vault.VaultEntry
import app.dumulbungkus.vault.VaultForm
import app.dumulbungkus.vault.VaultSearch
import app.dumulbungkus.vaultsession.VaultClip
import app.dumulbungkus.vaultsession.VaultHolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.397 (password manager, batch 3): UI vault manual (daftar, cari, tambah/ubah/hapus entri, buat vault, buka kunci, ganti kata
 * sandi utama, atur kunci otomatis, salin username/sandi, generator). Tanpa capture dan tanpa autofill (batch 5 dan 6); ekspor/impor
 * terenkripsi ada di [VaultTransfer] (v0.36.399, batch 4b). Semua keputusan sah/tidak ada di logika murni package `vault` ([VaultForm], [VaultSearch], [MasterPolicy]),
 * layar ini hanya menampilkan dan memanggil [Vault] lewat [VaultHolder].
 *
 * Aturan yang dijaga di sini (dikunci [app.dumulbungkus.ui.VaultUiBoundaryTest]):
 * - tidak ada `rememberSaveable`: isian kata sandi tidak boleh masuk saved-state Bundle;
 * - semua dialog memakai [SecureDialog] (jendela dialog tidak mewarisi FLAG_SECURE Activity);
 * - kata sandi utama hanya lewat [VaultHolder] (yang menimpa nol salinan CharArray); meter kekuatan juga lewat [SecretChars];
 * - operasi PBKDF2 (buat, buka, ganti sandi utama) di Dispatchers.IO; operasi vault tidak dipanggil dari komposisi;
 * - kunci otomatis: sentuhan dan ketikan menghitung aktivitas, pewaktu 1 detik memanggil [Vault.lockIfExpired] (yang TIDAK
 *   menghitung aktivitas); begitu terkunci, daftar entri dan isian yang sedang diedit dibuang dari state.
 */
internal val SecureDialog = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

private sealed interface VaultPage {
    data object Home : VaultPage
    data object Settings : VaultPage

    data object Transfer : VaultPage
    data class Entry(val id: String?, val updatedAt: Long? = null) : VaultPage
}

private class Msg(val text: String, val ok: Boolean = false)

@Composable
internal fun VaultRoot(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val vault = remember { VaultHolder.get(ctx) }
    val scope = rememberCoroutineScope()
    var exists by remember { mutableStateOf(vault.exists()) }
    var unlocked by remember { mutableStateOf(!vault.lockIfExpired()) }
    var entries by remember { mutableStateOf<List<VaultEntry>>(emptyList()) }
    var page by remember { mutableStateOf<VaultPage>(VaultPage.Home) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Msg?>(null) }
    var query by remember { mutableStateOf("") }
    var minutes by remember { mutableIntStateOf(VaultHolder.autoLockMinutes(ctx)) }
    var changeRev by remember { mutableIntStateOf(0) }

    fun text(res: Int) = ctx.getString(res)

    fun dropSession() {
        unlocked = false
        entries = emptyList()
        page = VaultPage.Home
        query = ""
        message = null
    }

    /** Muat ulang daftar dari vault; null dari vault = baru saja terkunci otomatis. */
    fun reload() {
        val list = vault.entries()
        if (list == null) dropSession() else entries = list
    }

    fun lockNow() {
        VaultClip.clearNow(ctx)
        vault.lock()
        dropSession()
    }

    // v0.36.399 (batch 4b): ekspor/impor. Pemilih SAF dipasang di akar (bukan di halamannya) supaya hasilnya tetap sampai walau kunci
    // otomatis menutup halaman saat pemilih masih terbuka; tahap impor (isi hasil dekripsi) dibuang tiap kali vault terkunci.
    val transfer = rememberVaultTransfer(
        vault = vault,
        scope = scope,
        setBusy = { busy = it },
        onLocked = { dropSession() },
        onImported = {
            reload()
            page = VaultPage.Home
        },
    )
    LaunchedEffect(unlocked) { if (!unlocked) transfer.clearImport() }

    LaunchedEffect(Unit) { if (unlocked) reload() }

    // pewaktu kunci otomatis; berhenti selama operasi PBKDF2 supaya thread UI tidak menunggu kunci vault yang sedang dipegang thread IO
    LaunchedEffect(unlocked, busy) {
        while (unlocked && !busy) {
            delay(1000)
            if (vault.lockIfExpired()) dropSession()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        vault.autoLock.onForeground() // v0.36.407: bersihkan catatan latar kalau belum lewat batas
        if (unlocked && !busy && vault.lockIfExpired()) dropSession()
    }
    BackHandler(enabled = unlocked && page != VaultPage.Home) {
        when {
            page == VaultPage.Transfer && transfer.stage != null -> transfer.clearImport()
            page == VaultPage.Transfer -> page = VaultPage.Settings
            else -> page = VaultPage.Home
        }
        message = null
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        vault.autoLock.touch()
                    }
                }
            },
        color = MaterialTheme.colorScheme.background,
    ) {
        val onActivity = { vault.autoLock.touch() }
        val p = page
        when {
            !exists -> SetupScreen(
                busy = busy,
                message = message,
                onActivity = onActivity,
                onBack = onClose,
                onSubmit = { pass ->
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            val r = try {
                                withContext(Dispatchers.IO) { VaultHolder.create(ctx, pass) }
                            } catch (e: CancellationException) {
                                vault.lock() // layar ditutup saat PBKDF2 jalan: jangan tinggalkan vault terbuka tanpa layar
                                throw e
                            }
                            when (r) {
                                Vault.CreateResult.Created -> {
                                    exists = true
                                    unlocked = true
                                    reload()
                                }
                                Vault.CreateResult.AlreadyExists -> {
                                    exists = true
                                    message = Msg(text(R.string.vault_err_exists))
                                }
                                Vault.CreateResult.TooShort -> message = Msg(ctx.getString(R.string.vault_err_short, MasterPolicy.MIN_LENGTH))
                                Vault.CreateResult.Unsupported -> message = Msg(text(R.string.vault_err_unsupported))
                                Vault.CreateResult.WriteFailed -> message = Msg(text(R.string.vault_err_write))
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            !unlocked -> UnlockScreen(
                busy = busy,
                message = message,
                onBack = onClose,
                onSubmit = { pass ->
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            val r = try {
                                withContext(Dispatchers.IO) { VaultHolder.unlock(ctx, pass) }
                            } catch (e: CancellationException) {
                                vault.lock()
                                throw e
                            }
                            when (r) {
                                Vault.UnlockResult.Unlocked -> {
                                    unlocked = true
                                    reload()
                                }
                                Vault.UnlockResult.WrongPassword -> message = Msg(text(R.string.vault_err_wrong))
                                Vault.UnlockResult.Corrupt -> message = Msg(text(R.string.vault_err_corrupt))
                                Vault.UnlockResult.Unsupported -> message = Msg(text(R.string.vault_err_unsupported))
                                Vault.UnlockResult.Missing -> {
                                    exists = vault.exists()
                                    message = Msg(text(R.string.vault_err_missing))
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            p is VaultPage.Entry -> EntryScreen(
                existing = p.id?.let { id -> entries.firstOrNull { it.id == id } },
                busy = busy,
                message = message,
                onActivity = onActivity,
                onBack = {
                    page = VaultPage.Home
                    message = null
                },
                onSave = { f ->
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            val r = withContext(Dispatchers.IO) {
                                if (p.id == null) {
                                    vault.add(f.title, f.origin, f.username, f.password, f.notes)
                                } else {
                                    vault.update(p.id, f.title, f.origin, f.username, f.password, f.notes, p.updatedAt)
                                }
                            }
                            when (r) {
                                is Vault.EditResult.Saved -> {
                                    reload()
                                    page = VaultPage.Home
                                }
                                is Vault.EditResult.SavedMirrorFailed -> {
                                    reload()
                                    page = VaultPage.Home
                                    message = Msg(text(R.string.vault_mirror_failed))
                                }
                                is Vault.EditResult.SavedNotDurable -> {
                                    reload()
                                    page = VaultPage.Home
                                    message = Msg(text(R.string.vault_saved_not_durable))
                                }
                                is Vault.EditResult.Invalid -> message = Msg(r.reason.replaceFirstChar { it.uppercase() })
                                Vault.EditResult.Locked -> dropSession()
                                Vault.EditResult.Stale -> {
                                    reload() // daftar disegarkan, formulir tetap supaya ketikan tidak hilang
                                    message = Msg(text(R.string.vault_entry_stale))
                                }
                                Vault.EditResult.NotFound -> {
                                    reload()
                                    page = VaultPage.Home
                                }
                                Vault.EditResult.WriteFailed -> message = Msg(text(R.string.vault_err_write))
                                Vault.EditResult.TooLarge -> message = Msg(text(R.string.vault_err_too_large))
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
                onDelete = {
                    val id = p.id ?: return@EntryScreen
                    scope.launch {
                        busy = true
                        try {
                            val r = withContext(Dispatchers.IO) { vault.delete(id) }
                            when (r) {
                                is Vault.EditResult.Saved, Vault.EditResult.NotFound -> {
                                    reload()
                                    page = VaultPage.Home
                                }
                                is Vault.EditResult.SavedMirrorFailed -> {
                                    reload()
                                    page = VaultPage.Home
                                    message = Msg(text(R.string.vault_mirror_failed))
                                }
                                is Vault.EditResult.SavedNotDurable -> {
                                    reload()
                                    page = VaultPage.Home
                                    message = Msg(text(R.string.vault_saved_not_durable))
                                }
                                Vault.EditResult.Locked -> dropSession()
                                Vault.EditResult.Stale -> {
                                    reload()
                                    page = VaultPage.Home
                                    message = Msg(text(R.string.vault_entry_stale))
                                }
                                Vault.EditResult.WriteFailed -> message = Msg(text(R.string.vault_err_write))
                                Vault.EditResult.TooLarge -> message = Msg(text(R.string.vault_err_too_large))
                                is Vault.EditResult.Invalid -> message = Msg(r.reason)
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            p is VaultPage.Transfer -> TransferScreen(
                transfer = transfer,
                entryCount = entries.size,
                busy = busy,
                onActivity = onActivity,
                onBack = {
                    page = VaultPage.Settings
                    message = null
                },
            )
            p is VaultPage.Settings -> SettingsScreen(
                minutes = minutes,
                busy = busy,
                message = message,
                changeRev = changeRev,
                onActivity = onActivity,
                onBack = {
                    page = VaultPage.Home
                    message = null
                },
                onSetMinutes = { m ->
                    if (VaultHolder.setAutoLockMinutes(ctx, m)) minutes = m
                },
                onTransfer = {
                    message = null
                    page = VaultPage.Transfer
                },
                onChangeMaster = { old, new ->
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            val r = withContext(Dispatchers.IO) { VaultHolder.changeMaster(ctx, old, new) }
                            when (r) {
                                Vault.ChangeMasterResult.Changed -> {
                                    changeRev++
                                    message = Msg(text(R.string.vault_master_changed), ok = true)
                                }
                                Vault.ChangeMasterResult.ChangedNotDurable -> {
                                    changeRev++
                                    message = Msg(text(R.string.vault_saved_not_durable))
                                }
                                Vault.ChangeMasterResult.ChangedMirrorFailed -> {
                                    changeRev++
                                    message = Msg(text(R.string.vault_mirror_failed))
                                }
                                Vault.ChangeMasterResult.ChangedCleanupFailed -> {
                                    changeRev++
                                    message = Msg(text(R.string.vault_cleanup_failed))
                                }
                                Vault.ChangeMasterResult.ChangedMirrorAndCleanupFailed -> {
                                    changeRev++
                                    message = Msg(text(R.string.vault_mirror_cleanup_failed))
                                }
                                Vault.ChangeMasterResult.Locked -> dropSession()
                                Vault.ChangeMasterResult.WrongPassword -> message = Msg(text(R.string.vault_err_wrong_old))
                                Vault.ChangeMasterResult.TooShort -> message = Msg(ctx.getString(R.string.vault_err_short, MasterPolicy.MIN_LENGTH))
                                Vault.ChangeMasterResult.Unsupported -> message = Msg(text(R.string.vault_err_unsupported))
                                Vault.ChangeMasterResult.WriteFailed -> message = Msg(text(R.string.vault_err_write))
                            }
                        } finally {
                            busy = false
                        }
                    }
                },
                onLockNow = { lockNow() },
            )
            else -> HomeScreen(
                entries = entries,
                query = query,
                onQuery = {
                    query = it
                    onActivity()
                },
                onAdd = {
                    message = null
                    page = VaultPage.Entry(null)
                },
                onOpen = {
                    message = null
                    page = VaultPage.Entry(it.id, it.updatedAt)
                },
                onSettings = {
                    message = null
                    page = VaultPage.Settings
                },
                onLock = { lockNow() },
                onBack = onClose,
            )
        }
    }
}

@Composable
internal fun ScreenColumn(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun TitleRow(@androidx.annotation.StringRes title: Int, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onBack) {
            Icon(painter = painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.vault_back))
        }
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
private fun MessageText(message: Msg?) {
    if (message == null) return
    Text(
        text = message.text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (message.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

@Composable
internal fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    @androidx.annotation.StringRes label: Int,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        isError = isError,
        label = { Text(stringResource(label)) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun SetupScreen(busy: Boolean, message: Msg?, onActivity: () -> Unit, onBack: () -> Unit, onSubmit: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var understood by remember { mutableStateOf(false) }
    val strength = remember(pass) { SecretChars.use(pass) { MasterPolicy.strength(it) } }
    val mismatch = again.isNotEmpty() && again != pass
    val canSubmit = !busy && understood && strength != MasterPolicy.Strength.TooShort && pass == again
    ScreenColumn {
        TitleRow(R.string.vault_title, onBack)
        Section {
            Text(text = stringResource(R.string.vault_setup_title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.vault_setup_desc), style = MaterialTheme.typography.bodyMedium)
            Text(
                text = stringResource(R.string.vault_setup_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        SecretField(pass, { pass = it; onActivity() }, R.string.vault_master_label, isError = pass.isNotEmpty() && strength == MasterPolicy.Strength.TooShort)
        Text(
            text = stringResource(
                when (strength) {
                    MasterPolicy.Strength.TooShort -> R.string.vault_strength_short
                    MasterPolicy.Strength.Weak -> R.string.vault_strength_weak
                    MasterPolicy.Strength.Good -> R.string.vault_strength_good
                    MasterPolicy.Strength.Strong -> R.string.vault_strength_strong
                },
                MasterPolicy.MIN_LENGTH,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SecretField(again, { again = it; onActivity() }, R.string.vault_master_again, isError = mismatch)
        if (mismatch) {
            Text(text = stringResource(R.string.vault_err_mismatch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { understood = !understood }) {
            Checkbox(checked = understood, onCheckedChange = { understood = it })
            Text(text = stringResource(R.string.vault_setup_understood), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
        Button(onClick = { onSubmit(pass) }, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (busy) R.string.vault_creating else R.string.vault_create))
        }
        MessageText(message)
    }
}

@Composable
private fun UnlockScreen(busy: Boolean, message: Msg?, onBack: () -> Unit, onSubmit: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    fun submit() {
        if (busy || pass.isEmpty()) return
        val p = pass
        pass = "" // kolom dikosongkan segera: sandi yang salah tidak perlu ditahan di state layar
        onSubmit(p)
    }
    ScreenColumn {
        TitleRow(R.string.vault_title, onBack)
        Section {
            Text(text = stringResource(R.string.vault_unlock_title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.vault_unlock_desc), style = MaterialTheme.typography.bodyMedium)
        }
        SecretField(pass, { pass = it }, R.string.vault_master_label, imeAction = ImeAction.Done, onDone = { submit() })
        Button(onClick = { submit() }, enabled = !busy && pass.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            // spinner kecil selama PBKDF2 jalan, supaya jeda sesudah ketuk Buka tidak terasa macet
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(stringResource(if (busy) R.string.vault_unlocking else R.string.vault_unlock))
        }
        MessageText(message)
    }
}

@Composable
private fun HomeScreen(
    entries: List<VaultEntry>,
    query: String,
    onQuery: (String) -> Unit,
    onAdd: () -> Unit,
    onOpen: (VaultEntry) -> Unit,
    onSettings: () -> Unit,
    onLock: () -> Unit,
    onBack: () -> Unit,
) {
    val shown = remember(entries, query) { VaultSearch.filter(entries, query) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleRow(R.string.vault_title, onBack) {
            IconButton(onClick = onSettings) {
                Icon(painter = painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.vault_settings))
            }
            IconButton(onClick = onLock) {
                Icon(painter = painterResource(R.drawable.ic_lock), contentDescription = stringResource(R.string.vault_lock_now))
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            label = { Text(stringResource(R.string.vault_search)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vault_add))
        }
        if (entries.isEmpty()) {
            Text(text = stringResource(R.string.vault_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (shown.isEmpty()) {
            Text(text = stringResource(R.string.vault_no_match), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(shown, key = { it.id }) { e -> EntryRow(e) { onOpen(e) } }
            }
        }
    }
}

@Composable
private fun EntryRow(e: VaultEntry, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = e.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOf(e.username, VaultSearch.display(e.origin)).filter { it.isNotEmpty() }.joinToString(" \u00b7 ")
            if (sub.isNotEmpty()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EntryScreen(
    existing: VaultEntry?,
    busy: Boolean,
    message: Msg?,
    onActivity: () -> Unit,
    onBack: () -> Unit,
    onSave: (VaultForm.Fields) -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var origin by remember { mutableStateOf(existing?.origin ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(existing?.password ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var show by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf<VaultForm.Result.Bad?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var askReplace by remember { mutableStateOf(false) }
    var genLen by remember { mutableIntStateOf(20) }
    var genSymbols by remember { mutableStateOf(true) }

    fun edit(block: () -> Unit) {
        block()
        bad = null
        onActivity()
    }

    fun generate() {
        password = PasswordGenerator.generate(PasswordGenerator.Options(length = genLen, symbols = genSymbols))
        show = true
        bad = null
        onActivity()
    }

    fun copy(label: String, value: String) {
        if (value.isEmpty()) return
        VaultClip.copy(ctx, label, value)
        GlassToast.makeText(ctx, R.string.vault_copied, Toast.LENGTH_SHORT).show()
    }

    fun field(f: VaultForm.Field) = bad?.takeIf { it.field == f }

    ScreenColumn {
        TitleRow(if (existing == null) R.string.vault_entry_new else R.string.vault_entry_edit, onBack)
        OutlinedTextField(
            value = title,
            onValueChange = { edit { title = it } },
            singleLine = true,
            isError = field(VaultForm.Field.Title) != null,
            label = { Text(stringResource(R.string.vault_f_title)) },
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(field(VaultForm.Field.Title))
        OutlinedTextField(
            value = origin,
            onValueChange = { edit { origin = it } },
            singleLine = true,
            isError = field(VaultForm.Field.Origin) != null,
            label = { Text(stringResource(R.string.vault_f_origin)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(field(VaultForm.Field.Origin))
        Text(text = stringResource(R.string.vault_f_origin_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = username,
            onValueChange = { edit { username = it } },
            singleLine = true,
            isError = field(VaultForm.Field.Username) != null,
            label = { Text(stringResource(R.string.vault_f_username)) },
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(field(VaultForm.Field.Username))
        OutlinedTextField(
            value = password,
            onValueChange = { edit { password = it } },
            singleLine = true,
            isError = field(VaultForm.Field.Password) != null,
            label = { Text(stringResource(R.string.vault_f_password)) },
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            trailingIcon = {
                TextButton(onClick = { show = !show }) { Text(stringResource(if (show) R.string.vault_hide else R.string.vault_show)) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(field(VaultForm.Field.Password))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { copy("username", username.trim()) }, enabled = username.isNotBlank(), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.vault_copy_user))
            }
            OutlinedButton(onClick = { copy("password", password) }, enabled = password.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.vault_copy_pass))
            }
        }
        Section {
            Text(text = stringResource(R.string.vault_gen_title), style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = stringResource(R.string.vault_gen_length, genLen), modifier = Modifier.weight(1f))
                TextButton(onClick = { genLen = (genLen - 2).coerceAtLeast(PasswordGenerator.MIN_LENGTH); onActivity() }) { Text("\u2212") }
                TextButton(onClick = { genLen = (genLen + 2).coerceAtMost(GEN_MAX); onActivity() }) { Text("+") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = stringResource(R.string.vault_gen_symbols), modifier = Modifier.weight(1f).padding(end = 12.dp))
                Switch(checked = genSymbols, onCheckedChange = { genSymbols = it; onActivity() })
            }
            OutlinedButton(onClick = { if (password.isEmpty()) generate() else askReplace = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vault_gen_button))
            }
        }
        OutlinedTextField(
            value = notes,
            onValueChange = { edit { notes = it } },
            minLines = 3,
            isError = field(VaultForm.Field.Notes) != null,
            label = { Text(stringResource(R.string.vault_f_notes)) },
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(field(VaultForm.Field.Notes))
        MessageText(message)
        Button(
            onClick = {
                when (val r = VaultForm.validate(title, origin, username, password, notes)) {
                    is VaultForm.Result.Bad -> bad = r
                    is VaultForm.Result.Ok -> onSave(r.fields)
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.vault_save)) }
        if (existing != null) {
            OutlinedButton(onClick = { askDelete = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.vault_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            properties = SecureDialog,
            title = { Text(stringResource(R.string.vault_delete_title)) },
            text = { Text(stringResource(R.string.vault_delete_msg, existing?.title ?: "")) },
            confirmButton = {
                TextButton(onClick = { askDelete = false; onDelete() }) { Text(stringResource(R.string.vault_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }
    if (askReplace) {
        AlertDialog(
            onDismissRequest = { askReplace = false },
            properties = SecureDialog,
            title = { Text(stringResource(R.string.vault_replace_title)) },
            text = { Text(stringResource(R.string.vault_replace_msg)) },
            confirmButton = {
                TextButton(onClick = { askReplace = false; generate() }) { Text(stringResource(R.string.vault_replace_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { askReplace = false }) { Text(stringResource(R.string.btn_cancel)) }
            },
        )
    }
}

private const val GEN_MAX = 64

@Composable
private fun FieldError(bad: VaultForm.Result.Bad?) {
    if (bad == null) return
    Text(text = bad.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun SettingsScreen(
    minutes: Int,
    busy: Boolean,
    message: Msg?,
    changeRev: Int,
    onActivity: () -> Unit,
    onBack: () -> Unit,
    onSetMinutes: (Int) -> Unit,
    onTransfer: () -> Unit,
    onChangeMaster: (String, String) -> Unit,
    onLockNow: () -> Unit,
) {
    var old by remember(changeRev) { mutableStateOf("") }
    var new by remember(changeRev) { mutableStateOf("") }
    var again by remember(changeRev) { mutableStateOf("") }
    val strength = remember(new) { SecretChars.use(new) { MasterPolicy.strength(it) } }
    val mismatch = again.isNotEmpty() && again != new
    val canChange = !busy && old.isNotEmpty() && strength != MasterPolicy.Strength.TooShort && new == again
    ScreenColumn {
        TitleRow(R.string.vault_settings, onBack)
        Section {
            Text(text = stringResource(R.string.vault_autolock_title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.vault_autolock_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // daftar pilihan vertikal: empat tombol sejajar bikin teks "15 menit" terpotong/turun baris di layar sempit
            Column(modifier = Modifier.fillMaxWidth()) {
                for (m in AutoLock.OPTIONS_MINUTES) {
                    val label = if (m == AutoLock.NEVER_MINUTES) stringResource(R.string.vault_autolock_never)
                    else stringResource(R.string.vault_minutes, m)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = m == minutes, role = Role.RadioButton, onClick = { onSetMinutes(m) })
                            .padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = m == minutes, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (minutes == AutoLock.NEVER_MINUTES) {
                Text(
                    text = stringResource(R.string.vault_autolock_never_warn),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Section {
            Text(text = stringResource(R.string.vault_xfer_title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.vault_xfer_settings_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onTransfer, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vault_xfer_open))
            }
        }
        Section {
            Text(text = stringResource(R.string.vault_change_title), style = MaterialTheme.typography.titleMedium)
            SecretField(old, { old = it; onActivity() }, R.string.vault_master_old)
            SecretField(new, { new = it; onActivity() }, R.string.vault_master_new)
            Text(
                text = stringResource(
                    when (strength) {
                        MasterPolicy.Strength.TooShort -> R.string.vault_strength_short
                        MasterPolicy.Strength.Weak -> R.string.vault_strength_weak
                        MasterPolicy.Strength.Good -> R.string.vault_strength_good
                        MasterPolicy.Strength.Strong -> R.string.vault_strength_strong
                    },
                    MasterPolicy.MIN_LENGTH,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecretField(again, { again = it; onActivity() }, R.string.vault_master_again, isError = mismatch, imeAction = ImeAction.Done)
            if (mismatch) {
                Text(text = stringResource(R.string.vault_err_mismatch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = { onChangeMaster(old, new) }, enabled = canChange, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vault_change_button))
            }
            MessageText(message)
        }
        OutlinedButton(onClick = onLockNow, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.vault_lock_now)) }
    }
}
