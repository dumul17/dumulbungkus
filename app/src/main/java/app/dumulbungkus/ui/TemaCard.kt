package app.dumulbungkus.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.core.TemaMode
import app.dumulbungkus.core.ThemeContrast
import app.dumulbungkus.core.ThemeJson
import app.dumulbungkus.core.ThemePalette
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.SafPerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * v0.36.475 (tema ekspor-impor, patch 2): kartu Tema di tab Lainnya, sejajar [BackupCard]: nama tema aktif dan "Kembali ke bawaan".
 * v0.36.476 (patch 3): Ekspor (palet aktif LENGKAP ke `bungkus-tema-<nama>.json`) dan Impor (pilih berkas, validasi, pratinjau, lalu
 * Terapkan). Pola SAF sama dengan [BackupCard]. Berkas dari luar tidak dipercaya: dibaca paling banyak 64 KB, nilai yang salah menolak
 * SELURUH impor dengan menyebut kuncinya ([ThemeJson.parse]); kontras yang buruk hanya diperingatkan di pratinjau, tidak memblokir.
 * Diterapkan tanpa restart: [TemaAktif] adalah state Compose.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TemaCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ThemeJson.Hasil.Ok?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) } // v0.36.629: snapshot sebelum pemilih dibuka

    fun say(@StringRes res: Int, vararg args: Any) {
        GlassToast.makeText(ctx, ctx.getString(res, *args), Toast.LENGTH_LONG).show()
    }

    val aktif = when {
        TemaAktif.bawaan -> stringResource(
            when (TemaAktif.mode) {
                TemaMode.SISTEM -> R.string.tema_bawaan_sistem
                TemaMode.TERANG -> R.string.tema_bawaan_terang
                TemaMode.GELAP -> R.string.tema_bawaan_gelap
            },
        )
        TemaAktif.nama.isEmpty() -> stringResource(R.string.tema_tanpa_nama)
        else -> TemaAktif.nama
    }
    // v0.36.478: nama ekspor mengikuti palet yang tampil (netral bawaan atau stok hijau daun).
    val namaPaletBawaan = stringResource(
        when (TemaAktif.palet) {
            ThemePalette.Terang -> R.string.br_tema_name_light
            ThemePalette.HijauDaun -> R.string.br_tema_name_leaf
            ThemePalette.HijauDaunTerang -> R.string.br_tema_name_leaf_light
            else -> R.string.br_tema_name_dark
        },
    )
    val namaEkspor = TemaAktif.nama.ifEmpty { namaPaletBawaan }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val teks = pendingExport
        pendingExport = null
        if (uri != null && teks == null) {
            // v0.36.629: proses mati selagi pemilih terbuka; berkas kosong dibuang, user diberi tahu
            scope.launch(Dispatchers.IO) {
                if (SafPerms.discardIfEmpty(ctx, uri)) SafFinal.removed(ctx, uri)
            }
            say(R.string.picker_state_lost)
        } else if (uri != null && teks != null) {
            scope.launch {
                working = true
                val err: String? = withContext(Dispatchers.IO) {
                    try {
                        val stream = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException(ctx.getString(R.string.br_tema_write_fail))
                        stream.use { it.write(teks.toByteArray(Charsets.UTF_8)) }
                        null
                    } catch (e: Exception) {
                        e.message ?: e.javaClass.simpleName
                    }
                }
                working = false
                if (err == null) say(R.string.tema_export_ok) else say(R.string.tema_export_fail, err)
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                working = true
                val hasil: ThemeJson.Hasil? = withContext(Dispatchers.IO) {
                    try {
                        ctx.contentResolver.openInputStream(uri)?.use { ThemeJson.baca(it) }
                    } catch (e: Exception) {
                        null
                    }
                }
                working = false
                when (hasil) {
                    null -> say(R.string.tema_import_unreadable)
                    is ThemeJson.Hasil.Gagal -> say(R.string.tema_import_invalid, hasil.pesan)
                    is ThemeJson.Hasil.Ok -> pending = hasil
                }
            }
        }
    }

    pending?.let { h ->
        val peringatan = remember(h) { ThemeContrast.peringatan(h.palet) }
        val nama = h.nama.ifEmpty { stringResource(R.string.tema_tanpa_nama) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.tema_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = nama, style = MaterialTheme.typography.titleSmall)
                    TemaSwatch(h.palet)
                    if (h.kunciTakDikenal.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.tema_preview_unknown, h.kunciTakDikenal.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (peringatan.isNotEmpty()) {
                        Text(text = stringResource(R.string.tema_preview_warn_title), style = MaterialTheme.typography.bodyMedium)
                        for (w in peringatan) Text(text = w, style = MaterialTheme.typography.bodySmall, color = Cyber.Amber)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    TemaAktif.terapkan(ctx, h.nama, h.palet)
                    pending = null
                    say(R.string.tema_applied, nama)
                }) { Text(stringResource(R.string.tema_preview_apply)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }

    var rincianTema by rememberSaveable { mutableStateOf(false) }
    var rincianStok by rememberSaveable { mutableStateOf(false) }
    // nama stok yang disimpan tetap nama Indonesia lama (kunci simpanan); yang tampil label resource-nya
    val stok = listOf(
        Triple("Hijau Daun", R.string.br_tema_name_leaf, ThemePalette.HijauDaun),
        Triple("Hijau Daun Terang", R.string.br_tema_name_leaf_light, ThemePalette.HijauDaunTerang),
    )
    val stokAktifEntri = stok.firstOrNull { (nama, _, palet) -> !TemaAktif.bawaan && TemaAktif.nama == nama && TemaAktif.palet == palet }
    val stokAktif = stokAktifEntri?.first
    val stokAktifLabel = if (stokAktifEntri != null) stringResource(stokAktifEntri.second) else "\u2014"
    val tepi = Modifier.padding(horizontal = 16.dp)

    LainnyaBaris(R.drawable.ic_palette, stringResource(R.string.tema_title), aktif, { rincianTema = !rincianTema }, tepi) {
        LainnyaPanah(rincianTema)
    }
    // v0.36.488: chevron Theme melipat seluruh rincian (mode, stok, ekspor/impor, reset); bawaan tertutup ringkas
    // seperti baris Lainnya lain. Launcher SAF, pending, dan working dipegang di atas, jadi menutup tidak membuang apa pun.
    if (rincianTema) {
        LainnyaRincian(rincianTema) {
            Text(
                text = stringResource(R.string.tema_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // v0.36.477: pilihan mode bawaan; tema kustom tetap menang, mode berlaku begitu kembali ke bawaan.
        Row(modifier = tepi.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((mode, label) in listOf(
                TemaMode.SISTEM to R.string.tema_mode_sistem,
                TemaMode.TERANG to R.string.tema_mode_terang,
                TemaMode.GELAP to R.string.tema_mode_gelap,
            )) {
                FilterChip(
                    selected = TemaAktif.mode == mode,
                    onClick = { TemaAktif.setMode(ctx, mode) },
                    enabled = !working,
                    label = { Text(stringResource(label), maxLines = 1) },
                )
            }
        }
        if (!TemaAktif.bawaan) {
            Text(
                text = stringResource(R.string.tema_mode_kustom_menang),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = tepi,
            )
        }
        LainnyaGaris()
        // v0.36.478: stok tema bonus hijau daun (bawaan sampai 477); sekali ketuk berlaku seperti tema kustom.
        LainnyaBaris(R.drawable.ic_palette, stringResource(R.string.tema_stok_judul), stokAktifLabel, { rincianStok = !rincianStok }, tepi) {
            LainnyaPanah(rincianStok)
        }
        LainnyaRincian(rincianStok) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((nama, labelRes, palet) in stok) {
                    val label = stringResource(labelRes)
                    FilterChip(
                        selected = nama == stokAktif,
                        onClick = {
                            if (nama != stokAktif) {
                                TemaAktif.terapkan(ctx, nama, palet)
                                say(R.string.tema_applied, label)
                            }
                        },
                        enabled = !working,
                        label = { Text(label) },
                    )
                }
            }
        }
        LainnyaGaris()
        LainnyaBaris(
            R.drawable.ic_save,
            stringResource(R.string.tema_export),
            stringResource(R.string.tema_export_desc),
            { pendingExport = ThemeJson.serialize(namaEkspor, TemaAktif.palet); create.launch(ThemeJson.namaBerkas(namaEkspor)) },
            tepi,
            enabled = !working,
        ) { PanahAksi() }
        LainnyaGaris()
        LainnyaBaris(
            R.drawable.ic_folder_open,
            stringResource(R.string.tema_import),
            stringResource(R.string.tema_import_desc),
            { open.launch(arrayOf("*/*")) },
            tepi,
            enabled = !working,
        ) { PanahAksi() }
        LainnyaGaris()
        LainnyaBaris(
            R.drawable.ic_refresh,
            stringResource(R.string.tema_reset),
            stringResource(if (TemaAktif.bawaan) R.string.tema_reset_sudah else R.string.tema_reset_desc),
            {
                TemaAktif.kembaliKeBawaan(ctx)
                say(R.string.tema_reset_done)
            },
            tepi,
            enabled = !TemaAktif.bawaan && !working,
        ) { PanahAksi() }
    }
}

@Composable
private fun PanahAksi() {
    Icon(
        painter = painterResource(R.drawable.ic_arrow_forward),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(start = 8.dp).size(20.dp),
    )
}

/** Pratinjau impor: gradien latar, kartu (surface) dengan teksnya, dan dua aksen. Bukan render ulang seluruh app. */
@Composable
private fun TemaSwatch(p: ThemePalette) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(p.backgroundTop), Color(p.background), Color(p.backgroundBottom))))
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Color(p.surface)),
            contentAlignment = Alignment.Center,
        ) { Text(text = "Aa", color = Color(p.onSurface), style = MaterialTheme.typography.titleMedium) }
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(p.primary)))
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(p.accentB)))
    }
}
