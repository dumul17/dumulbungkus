package app.dumultera

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.system.Os
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Layar utama: login TeraBox, paste link, cek daftar file, lalu unduh semuanya sebagai satu .zip.
 * Unduhan sendiri dijalankan oleh [DownloadService]; layar ini hanya menampilkan keadaannya.
 */
class MainActivity : AppCompatActivity() {

    private val vm: MainViewModel by viewModels()

    private lateinit var statusText: TextView
    private lateinit var btnLogin: MaterialButton
    private lateinit var linkLayout: TextInputLayout
    private lateinit var linkInput: TextInputEditText
    private lateinit var btnPaste: MaterialButton
    private lateinit var btnCheck: MaterialButton
    private lateinit var btnHistory: MaterialButton
    private lateinit var btnRetry: MaterialButton
    private lateinit var btnResumeZip: MaterialButton
    private lateinit var retryHint: TextView
    private lateinit var checkBusy: LinearProgressIndicator
    private lateinit var resultCard: MaterialCardView
    private lateinit var resultTitle: TextView
    private lateinit var resultSummary: TextView
    private lateinit var selectAllRow: View
    private lateinit var checkAll: MaterialCheckBox
    private lateinit var rowList: RecyclerView
    private lateinit var adapter: RowAdapter
    private lateinit var btnDownload: MaterialButton
    private lateinit var checkWifiOnly: MaterialCheckBox
    private lateinit var checkAutoDelete: MaterialCheckBox
    private lateinit var searchInput: TextInputEditText
    private lateinit var chips: Map<FileKind, Chip>
    private lateinit var progressCard: MaterialCardView
    private lateinit var btnPause: MaterialButton
    private lateinit var progressTitle: TextView
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var progressOverall: TextView
    private lateinit var progressSpeed: TextView
    private lateinit var progressFile: TextView
    private lateinit var progressDetail: TextView
    private lateinit var messageText: TextView
    private lateinit var detailText: TextView

    private lateinit var rootLayout: View
    private lateinit var appVersion: TextView
    private lateinit var btnCloseSearch: MaterialButton
    private lateinit var checkKeepFolders: MaterialCheckBox
    private lateinit var checkToFolder: MaterialCheckBox
    private lateinit var headerGroup: View
    private lateinit var footerGroup: View

    /**
     * Mode cari: begitu kolom cari difokuskan/diketuk, bagian atas dan bawah disembunyikan supaya
     * kartu hasil mendapat seluruh ruang di atas keyboard. Tidak bergantung pada deteksi keyboard;
     * keluarnya lewat tombol Selesai, Back, tombol cari di keyboard, atau keyboard yang ditutup.
     */
    private var searchMode = false
    private var searchForced = false
    private var sawKeyboard = false
    private var keyboardOpen = false
    private var baseAvail = 0 // ruang kerja terbesar yang pernah terlihat (keyboard tertutup)

    /** Tombol Back saat mode cari: tutup keyboard dan kembali ke tampilan normal. */
    private val exitSearchOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            exitSearch()
        }
    }

    private var shownInfo: ShareInfo? = null

    /** Dialog tertunda yang sedang tampil (isinya di [MainViewModel.pendingDialog]); ditutup di [onDestroy]. */
    private var shownDialog: androidx.appcompat.app.AlertDialog? = null
    private var shownFor: PendingDialog? = null

    /** Cadangan saat TeraBox minta verifikasi: daftar file diambil lewat halaman web. */
    private val webFetch = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val info = WebFetchHub.take()
        if (r.resultCode == RESULT_OK && info != null) vm.useWebInfo(info) else vm.webFailed()
    }

    /** Pemilih lokasi simpan: user menentukan nama dan folder file .zip. */
    private val pickZip = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            startDownload(uri)
        } else {
            vm.retryInfo = null // batal memilih lokasi
        }
    }

    /** Pemilih zip lama untuk dilanjutkan (hasil unduhan yang gagal, terpotong, atau app ditutup paksa). */
    private val pickOldZip = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        val uri = r.data?.data
        if (r.resultCode == RESULT_OK && uri != null) startResumeFromZip(uri)
    }

    /** Pemilih folder tujuan (mode tanpa zip). Di Android 11+ folder Download dan root penyimpanan tidak bisa dipilih. */
    private val pickFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) startFolderDownload(uri)
    }

    /** Izin notifikasi (Android 13+). Ditolak pun unduhan tetap jalan, hanya tanpa notifikasi. */
    private val askNotification = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { proceedToPick() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        setupActions()
        watchKeyboard()
        showVersion()
        onBackPressedDispatcher.addCallback(this, exitSearchOnBack)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(vm.check, DownloadHub.state, vm.tree) { c, d, t -> Triple(c, d, t) }
                    .collect { (c, d, t) -> render(c, d, t) }
            }
        }

        // dibuka lewat menu Bagikan; hanya saat pertama dibuat supaya tidak diulang setelah recreate
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) offerClipboardLink()
    }

    /** Link dari menu Bagikan: isi kolom lalu langsung Cek. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val link = LinkFinder.find(intent.getStringExtra(Intent.EXTRA_TEXT))
        if (link == null) {
            Toast.makeText(this, R.string.share_no_link, Toast.LENGTH_LONG).show()
            return
        }
        useLink(link)
    }

    private fun useLink(link: String) {
        if (DownloadHub.isRunning) {
            Toast.makeText(this, R.string.busy_wait, Toast.LENGTH_SHORT).show()
            return
        }
        linkInput.setText(link)
        linkLayout.error = null
        runCheck()
    }

    /**
     * Tawarkan link TeraBox yang baru disalin. Di Android 12+ membaca isi clipboard memunculkan
     * toast sistem, jadi isinya hanya dibaca kalau clipboard berubah (dicek lewat timestamp).
     */
    private fun offerClipboardLink() {
        if (DownloadHub.isRunning || vm.check.value.loading) return
        val cm = getSystemService(ClipboardManager::class.java)
        val desc = cm.primaryClipDescription ?: return
        if (!desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
            !desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val stamp = desc.timestamp
            if (stamp == vm.lastClipStamp) return
            vm.lastClipStamp = stamp
        }
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        val link = LinkFinder.find(text) ?: return
        if (link == vm.lastOfferedLink || link == linkInput.text.toString().trim()) return
        vm.lastOfferedLink = link

        Snackbar.make(findViewById<View>(android.R.id.content), R.string.clip_found, 8000)
            .setAnchorView(btnDownload)
            .setAction(R.string.clip_use) { useLink(link) }
            .show()
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        appVersion = findViewById(R.id.appVersion)
        btnCloseSearch = findViewById(R.id.btnCloseSearch)
        checkKeepFolders = findViewById(R.id.checkKeepFolders)
        checkToFolder = findViewById(R.id.checkToFolder)
        headerGroup = findViewById(R.id.headerGroup)
        footerGroup = findViewById(R.id.footerGroup)
        statusText = findViewById(R.id.statusText)
        btnLogin = findViewById(R.id.btnLogin)
        linkLayout = findViewById(R.id.linkLayout)
        linkInput = findViewById(R.id.linkInput)
        btnPaste = findViewById(R.id.btnPaste)
        btnCheck = findViewById(R.id.btnCheck)
        btnHistory = findViewById(R.id.btnHistory)
        btnRetry = findViewById(R.id.btnRetry)
        btnResumeZip = findViewById(R.id.btnResumeZip)
        retryHint = findViewById(R.id.retryHint)
        checkBusy = findViewById(R.id.checkBusy)
        resultCard = findViewById(R.id.resultCard)
        resultTitle = findViewById(R.id.resultTitle)
        resultSummary = findViewById(R.id.resultSummary)
        selectAllRow = findViewById(R.id.selectAllRow)
        checkAll = findViewById(R.id.checkAll)
        rowList = findViewById(R.id.rowList)
        btnDownload = findViewById(R.id.btnDownload)
        checkWifiOnly = findViewById(R.id.checkWifiOnly)
        checkAutoDelete = findViewById(R.id.checkAutoDelete)
        searchInput = findViewById(R.id.searchInput)
        chips = mapOf(
            FileKind.VIDEO to findViewById<Chip>(R.id.chipVideo),
            FileKind.PHOTO to findViewById<Chip>(R.id.chipPhoto),
            FileKind.AUDIO to findViewById<Chip>(R.id.chipAudio),
            FileKind.DOC to findViewById<Chip>(R.id.chipDoc),
        )
        progressCard = findViewById(R.id.progressCard)
        btnPause = findViewById(R.id.btnPause)
        progressTitle = findViewById(R.id.progressTitle)
        progressBar = findViewById(R.id.progressBar)
        progressOverall = findViewById(R.id.progressOverall)
        progressSpeed = findViewById(R.id.progressSpeed)
        progressFile = findViewById(R.id.progressFile)
        progressDetail = findViewById(R.id.progressDetail)
        messageText = findViewById(R.id.messageText)
        detailText = findViewById(R.id.detailText)
    }

    private fun showVersion() {
        val name = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        appVersion.text = getString(R.string.version_fmt, name ?: "?")
        // pintu masuk tersembunyi ke UI Compose baru (eksperimen): tahan lama teks versi
        appVersion.setOnLongClickListener {
            startActivity(Intent(this, app.dumultera.ui.ComposeHostActivity::class.java))
            true
        }
    }

    /**
     * Memantau keyboard. ROM dan versi Android melaporkan ukuran layar dengan cara berbeda,
     * jadi dipakai tiga petunjuk sekaligus (cukup salah satu yang terdeteksi).
     * Petunjuk ini hanya dipakai untuk keluar otomatis dari mode cari saat keyboard ditutup.
     */
    private fun watchKeyboard() {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnGlobalLayoutListener {
            val open = detectKeyboard()
            if (open == keyboardOpen) return@addOnGlobalLayoutListener
            keyboardOpen = open
            if (open) {
                if (searchInput.hasFocus()) enterSearch()
                if (searchForced) sawKeyboard = true
            } else if (searchForced && sawKeyboard) {
                leaveSearch() // keyboard ditutup (mis. tombol Back)
            }
        }
    }

    private fun detectKeyboard(): Boolean {
        // 1) ruang kerja layar utama menyusut dibanding ukuran terbesar yang pernah terlihat
        val avail = rootLayout.height - rootLayout.paddingTop - rootLayout.paddingBottom
        if (avail > baseAvail) baseAvail = avail
        if (baseAvail > 0 && (baseAvail - avail) * 100 > baseAvail * 15) return true

        // 2) WindowInsets melaporkan keyboard tampil
        val insets = ViewCompat.getRootWindowInsets(rootLayout)
        if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return true

        // 3) area jendela yang terlihat berkurang
        val frame = Rect()
        rootLayout.getWindowVisibleDisplayFrame(frame)
        val screenH = rootLayout.rootView.height
        return screenH > 0 && (screenH - frame.bottom) * 100 > screenH * 15
    }

    private fun enterSearch() {
        if (resultCard.visibility != View.VISIBLE) return
        searchForced = true
        applySearchMode()
    }

    /** Keluar dari mode cari tanpa mengurus keyboard (dipakai saat keyboard sudah tertutup). */
    private fun leaveSearch() {
        searchForced = false
        sawKeyboard = false
        applySearchMode()
    }

    /** Tutup keyboard, pindahkan fokus keluar dari kolom cari, dan kembali ke tampilan normal. */
    private fun exitSearch() {
        getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(searchInput.windowToken, 0)
        rootLayout.requestFocus()
        leaveSearch()
    }

    private fun applySearchMode() {
        if (resultCard.visibility != View.VISIBLE) {
            searchForced = false
            sawKeyboard = false
        }
        val want = searchForced
        exitSearchOnBack.isEnabled = want
        btnCloseSearch.show(want)
        if (want == searchMode) return
        searchMode = want
        headerGroup.show(!want)
        footerGroup.show(!want)
    }

    private fun setupActions() {
        adapter = RowAdapter(
            onCheck = { vm.onCheck(it) },
            onClick = { vm.onRowClick(it) },
        )
        rowList.layoutManager = LinearLayoutManager(this)
        rowList.adapter = adapter
        (rowList.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        selectAllRow.setOnClickListener { vm.toggleAll() }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                vm.setQuery(s?.toString().orEmpty())
            }
        })
        searchInput.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                getSystemService(InputMethodManager::class.java)
                    .hideSoftInputFromWindow(v.windowToken, 0)
                exitSearch()
                true
            } else {
                false
            }
        }
        searchInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) enterSearch() else if (searchForced) leaveSearch()
        }
        searchInput.setOnClickListener { enterSearch() } // ketuk lagi kolom yang sudah fokus (keyboard tadi ditutup)
        btnCloseSearch.setOnClickListener { exitSearch() }
        for ((kind, chip) in chips) chip.setOnClickListener { vm.selectKind(kind) }

        btnLogin.setOnClickListener {
            val intent = Intent(this, LoginActivity::class.java)
                .putExtra("url", linkInput.text.toString().trim())
            startActivity(intent)
        }

        btnPaste.setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (text.isNullOrEmpty()) {
                Toast.makeText(this, R.string.paste_empty, Toast.LENGTH_SHORT).show()
            } else {
                linkInput.setText(LinkFinder.find(text) ?: text)
                linkLayout.error = null
            }
        }

        checkWifiOnly.isChecked = Prefs.wifiOnly(this)
        checkWifiOnly.setOnCheckedChangeListener { _, checked -> Prefs.setWifiOnly(this, checked) }

        checkAutoDelete.isChecked = Prefs.autoDeleteOldZip(this)
        checkAutoDelete.setOnCheckedChangeListener { _, checked -> Prefs.setAutoDeleteOldZip(this, checked) }

        checkKeepFolders.isChecked = Prefs.keepFolders(this)
        checkKeepFolders.setOnCheckedChangeListener { _, checked -> Prefs.setKeepFolders(this, checked) }

        checkToFolder.isChecked = Prefs.toFolder(this)
        checkToFolder.setOnCheckedChangeListener { _, checked -> Prefs.setToFolder(this, checked) }

        btnCheck.setOnClickListener { runCheck() }
        btnHistory.setOnClickListener { showHistory() }
        linkInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                runCheck()
                true
            } else {
                false
            }
        }

        btnRetry.setOnClickListener {
            val retry = (DownloadHub.state.value as? DownloadUi.Finished)?.retry
            if (retry == null || DownloadHub.isRunning) return@setOnClickListener
            vm.retryInfo = retry
            if (!retry.folder) vm.pendingName = retryZipName(retry.source)
            if (needsNotificationPermission()) {
                askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                proceedToPick()
            }
        }

        btnResumeZip.setOnClickListener { showResumeZipDialog() }

        btnPause.setOnClickListener {
            if (DownloadHub.isRunning) DownloadHub.requestPaused(!DownloadHub.paused)
        }

        btnDownload.setOnClickListener {
            if (DownloadHub.isRunning) {
                // tombol berfungsi sebagai "Batal" saat unduhan berjalan
                startService(
                    Intent(this, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL),
                )
            } else {
                val info = vm.check.value.info ?: return@setOnClickListener
                if (vm.selectedInfo() == null) return@setOnClickListener
                vm.pendingName = zipFileName(info)
                if (needsNotificationPermission()) {
                    askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    proceedToPick()
                }
            }
        }
    }

    /**
     * Langkah setelah izin notifikasi: coba ulang mode folder langsung jalan (folder sudah dikenal),
     * selain itu buka pemilih lokasi yang sesuai (folder atau file zip).
     */
    private fun proceedToPick() {
        val retry = vm.retryInfo
        when {
            retry != null && retry.folder -> {
                vm.retryInfo = null
                startFolderRetry(retry)
            }
            retry != null -> pickZip.launch(vm.pendingName)
            Prefs.toFolder(this) -> pickFolder.launch(null)
            else -> pickZip.launch(vm.pendingName)
        }
    }

    /** Jelaskan dulu apa yang akan terjadi, baru buka pemilih zip lama. */
    private fun showResumeZipDialog() {
        if (DownloadHub.isRunning) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.resume_zip_title)
            .setMessage(R.string.resume_zip_msg)
            .setPositiveButton(R.string.resume_zip_pick) { _, _ ->
                pickOldZip.launch(
                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(
                            Intent.EXTRA_MIME_TYPES,
                            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"),
                        )
                        .addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
                        ),
                )
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    /**
     * Zip lama sudah dipilih: seluruh file yang dicentang jadi rencana unduhan, lalu memakai jalur gabung zip yang
     * sama dengan Coba ulang (yang sudah utuh disalin, yang terpotong diteruskan, yang belum ada diunduh).
     */
    private fun startResumeFromZip(old: android.net.Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                old,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            try {
                contentResolver.takePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // izin sementara sudah cukup untuk membaca
            }
        }
        lifecycleScope.launch {
            // jangan sampai file bukan-zip dianggap zip lama lalu ditawarkan untuk dihapus
            val isZip = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(old)?.use {
                        val head = ByteArray(4)
                        it.read(head) == 4 && head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
                    } ?: false
                } catch (_: Exception) {
                    false
                }
            }
            if (!isZip) {
                Toast.makeText(this@MainActivity, R.string.resume_zip_not_zip, Toast.LENGTH_LONG).show()
                return@launch
            }
            decideResume(old)
        }
    }

    /**
     * Tentukan daftar file yang dilanjutkan: dari catatan unduhan zip ini, dari centangan sekarang, atau gabungan
     * keduanya. Kalau dua-duanya ada, user yang memilih.
     */
    private fun decideResume(old: android.net.Uri) {
        val session = Sessions.find(this, old.toString(), displayNameOf(old))
        val hasSelection = vm.selectedInfo() != null
        if (session == null) {
            if (hasSelection) continueResume(old) else showUnknownZip()
            return
        }
        if (!hasSelection) {
            confirmAutoResume(old, session)
            return
        }
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += getString(R.string.resume_opt_old, session.paths.size) to { startAutoResume(old, session) }
        options += getString(R.string.resume_opt_mine, vm.tree.value.selectedCount) to { continueResume(old) }
        if (Sessions.sameLink(session.link, vm.currentLink)) {
            options += getString(R.string.resume_opt_both, vm.unionCount(session.paths)) to {
                vm.selectOnly(session.paths, add = true)
                continueResume(old, session.keepFolders)
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.resume_known_title, session.title.ifEmpty { getString(R.string.old_zip_unnamed) }))
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    /** Zip tidak ada di catatan dan belum ada centangan: tidak ada daftar file yang bisa dipakai. */
    private fun showUnknownZip() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.resume_unknown_title)
            .setMessage(R.string.resume_unknown_msg)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** Zip dikenali dan belum ada centangan: tunjukkan cocok dengan unduhan apa, lalu lanjut otomatis kalau user setuju. */
    private fun confirmAutoResume(old: android.net.Uri, session: DlSession) {
        val ago = DateUtils.getRelativeTimeSpanString(
            session.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.resume_known_ok_title)
            .setMessage(
                getString(R.string.resume_known_msg, session.title.ifEmpty { session.link }, session.paths.size, ago),
            )
            .setPositiveButton(R.string.resume_go) { _, _ -> startAutoResume(old, session) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    /** Pakai daftar dari catatan: kalau hasil Cek link itu belum ada, Cek dulu, lanjutannya di [render]. */
    private fun startAutoResume(old: android.net.Uri, session: DlSession) {
        val c = vm.check.value
        if (c.loading) {
            Toast.makeText(this, R.string.resume_wait_check, Toast.LENGTH_SHORT).show()
            return
        }
        val req = ResumeRequest(old, session)
        if (c.info != null && Sessions.sameLink(session.link, vm.currentLink)) {
            finishAutoResume(req)
        } else {
            vm.pendingResume = req // dilanjutkan oleh render() begitu hasil Cek link ini sudah ada
            linkInput.setText(session.link)
            linkLayout.error = null
            runCheck()
        }
    }

    /** Hasil Cek link zip lama sudah ada: centang file dari catatan (yang masih ada di link), lalu lanjutkan. */
    private fun finishAutoResume(req: ResumeRequest) {
        val paths = req.session.paths
        val hit = vm.selectOnly(paths)
        if (hit == 0) {
            Toast.makeText(this, R.string.resume_none_match, Toast.LENGTH_LONG).show()
            return
        }
        if (hit < paths.size) {
            Toast.makeText(this, getString(R.string.resume_some_missing, paths.size - hit), Toast.LENGTH_LONG).show()
        }
        continueResume(req.old, req.session.keepFolders)
    }

    /**
     * Rencana unduhan dari centangan sekarang. [forceKeep]: setelan struktur folder zip lama kalau diketahui dari
     * catatan (setelan di layar disesuaikan); kalau null, ditebak dari nama entry di zip lama.
     */
    private fun continueResume(old: android.net.Uri, forceKeep: Boolean? = null) {
        val info = vm.selectedInfo() ?: return
        if (forceKeep != null && forceKeep != Prefs.keepFolders(this)) {
            checkKeepFolders.isChecked = forceKeep // pendengar checkbox ikut menyimpan setelannya
        }
        lifecycleScope.launch {
            val dl = ZipDownloader()
            val keep = Prefs.keepFolders(this@MainActivity)
            val plan = dl.plan(info, keep)
            if (plan.isEmpty()) return@launch
            if (forceKeep != null) {
                resumeWithPlan(old, plan)
                return@launch
            }
            // nama entry di zip lama lebih cocok dengan setelan struktur folder yang berlawanan? Kasih tahu, user yang memilih
            val names = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(old)?.use { dl.peekEntryNames(it, 10) } ?: emptyList<String>()
                } catch (_: Exception) {
                    emptyList<String>()
                }
            }
            val other = dl.plan(info, !keep)
            val here = plan.map { it.name }.toSet()
            val there = other.map { it.name }.toSet()
            if (names.count { it in there } > names.count { it in here }) {
                askFolderStructure(old, plan, other, keep)
            } else {
                resumeWithPlan(old, plan)
            }
        }
    }

    /** Lanjutkan dari zip lama dengan rencana unduhan [plan] (nama entry sudah mengikuti setelan struktur folder yang dipilih). */
    private fun resumeWithPlan(old: android.net.Uri, plan: List<FailedFile>) {
        vm.retryInfo = RetryPlan(old, plan, full = true)
        vm.pendingName = retryZipName(old)
        if (needsNotificationPermission()) {
            askNotification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            proceedToPick()
        }
    }

    /** Setelan struktur folder sekarang beda dari zip lama: tawarkan mengikuti zip lama, atau tetap seperti sekarang. */
    private fun askFolderStructure(
        old: android.net.Uri,
        current: List<FailedFile>,
        other: List<FailedFile>,
        keep: Boolean,
    ) {
        offer(PendingDialog.Structure(old, current, other, keep))
    }

    /** Folder tujuan sudah dipilih: simpan izinnya lalu mulai (file yang sama dengan ukuran sama akan dilewati). */
    private fun startFolderDownload(tree: android.net.Uri) {
        val info = vm.selectedInfo() ?: return
        beginDownload(tree, info, toFolder = true)
    }

    /** Coba ulang mode folder: unduh lagi file yang gagal ke folder yang sama. */
    private fun startFolderRetry(plan: RetryPlan) {
        val info = ShareInfo(title = "", files = plan.failed.map { it.file })
        beginDownload(plan.source, info, toFolder = true, items = plan.failed)
    }

    /** Link yang pernah berhasil di-Cek: ketuk untuk Cek lagi, tahan untuk hapus satu, atau Hapus semua. */
    private fun showHistory() {
        val items = History.load(this)
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.history_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val adapter = object : ArrayAdapter<HistoryItem>(
            this, android.R.layout.simple_list_item_2, android.R.id.text1, items,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                val h = items[position]
                v.findViewById<TextView>(android.R.id.text1).text = h.title.ifEmpty { h.link }
                val ago = DateUtils.getRelativeTimeSpanString(
                    h.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                )
                v.findViewById<TextView>(android.R.id.text2).text =
                    getString(R.string.history_meta, h.fileCount, formatSize(h.totalBytes), ago)
                return v
            }
        }
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history_title)
            .setAdapter(adapter) { _, which -> useLink(items[which].link) }
            .setNeutralButton(R.string.history_clear) { _, _ -> confirmClearHistory() }
            .setNegativeButton(R.string.btn_cancel, null)
            .create()
        dlg.setOnShowListener {
            dlg.listView.setOnItemLongClickListener { _, _, pos, _ ->
                History.remove(this, items[pos].link)
                dlg.dismiss()
                showHistory()
                true
            }
        }
        dlg.show()
    }

    private fun confirmClearHistory() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.history_clear_confirm)
            .setPositiveButton(R.string.history_clear) { _, _ -> History.clear(this) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun runCheck() {
        val url = linkInput.text.toString().trim()
        if (url.isEmpty()) {
            linkLayout.error = getString(R.string.err_empty_link)
            return
        }
        linkLayout.error = null
        if (!DownloadHub.isRunning) DownloadHub.set(DownloadUi.Idle) // hapus pesan unduhan lama
        vm.check(url)
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    /** Cek ruang kosong di lokasi yang dipilih; kalau kurang, tanya dulu sebelum lanjut. */
    private fun startDownload(uri: android.net.Uri) {
        // coba ulang: gabungkan zip lama + file gagal; kalau bukan, hanya file yang dicentang
        val retry = vm.retryInfo
        vm.retryInfo = null
        val info = if (retry != null) {
            ShareInfo(title = "", files = retry.failed.map { it.file })
        } else {
            vm.selectedInfo() ?: return
        }
        lifecycleScope.launch {
            // zip gabungan memuat isi zip lama + file gagal (bagian terpotong ikut dihitung penuh, jadi sedikit berlebih)
            // [full]: zip lama sudah tercakup di rencana unduhan, jadi ukurannya tidak ditambahkan lagi
            val needed = info.files.sumOf { it.size } + 64L * 1024 +
                (if (retry != null && !retry.full) withContext(Dispatchers.IO) { sizeOf(retry.source) } else 0L)
            val free = withContext(Dispatchers.IO) { freeBytesAt(uri) }
            if (free == null || free >= needed) {
                beginDownload(uri, info, retry)
                return@launch
            }
            offer(PendingDialog.Space(uri, info, retry, needed, free))
        }
    }

    /** Sisa ruang di penyimpanan tempat [uri] berada (bisa kartu SD), atau null kalau tidak bisa dicek. */
    private fun freeBytesAt(uri: android.net.Uri): Long? = try {
        contentResolver.openFileDescriptor(uri, "w")?.use { pfd ->
            val st = Os.fstatvfs(pfd.fileDescriptor)
            st.f_bavail * st.f_frsize
        }
    } catch (_: Exception) {
        null
    }

    /** Pemilih lokasi sudah membuat file zip kosong; hapus kalau user batal. */
    private fun discardEmptyZip(uri: android.net.Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (_: Exception) {
            // gagal dihapus tidak masalah, file kosong saja
        }
    }

    /** Kalau opsi "hanya Wi-Fi" aktif tapi sedang di data seluler, tanya dulu mau menunggu atau lanjut. */
    private fun beginDownload(
        uri: android.net.Uri,
        info: ShareInfo,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
    ) {
        val wifiOnly = Prefs.wifiOnly(this)
        if (!wifiOnly || !NetworkCheck.notOnWifi(this)) {
            launchDownload(uri, info, wifiOnly, retry, toFolder, items)
            return
        }
        offer(PendingDialog.Wifi(uri, info, retry, toFolder, items))
    }

    /** Catat daftar unduhan zip ini supaya "Lanjutkan dari zip lama" mengenalinya tanpa Cek dan memilih file lagi. */
    private fun recordSession(uri: android.net.Uri, info: ShareInfo, retry: RetryPlan?) {
        // coba ulang biasa hanya membawa file yang gagal: daftar lengkapnya diwarisi dari catatan zip lama
        val prev = retry?.let { Sessions.find(this, it.source.toString(), null) }
        val full = retry == null || retry.full
        val paths = if (full || prev == null) info.files.map { it.path } else prev.paths
        val link = if (full) vm.currentLink else prev?.link ?: vm.currentLink
        val keep = if (full) Prefs.keepFolders(this) else prev?.keepFolders ?: Prefs.keepFolders(this)
        val title = when {
            retry == null -> info.title
            retry.full -> vm.check.value.info?.title.orEmpty()
            else -> prev?.title.orEmpty()
        }
        runCatching {
            Sessions.add(
                this,
                DlSession(uri.toString(), displayNameOf(uri).orEmpty(), link, title, paths, keep, System.currentTimeMillis()),
            )
        }
    }

    private fun launchDownload(
        uri: android.net.Uri,
        info: ShareInfo,
        wifiOnly: Boolean,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
    ) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
            // tidak semua penyedia dokumen mendukung izin permanen; izin sementara sudah cukup
        }
        if (!toFolder) recordSession(uri, info, retry)
        DownloadHub.pending = PendingDownload(info, uri, wifiOnly, Prefs.keepFolders(this), retry, toFolder, items)
        DownloadHub.set(DownloadUi.Idle)
        ContextCompat.startForegroundService(this, Intent(this, DownloadService::class.java))
    }

    // ---------- tampilan ----------

    private fun render(c: CheckUi, d: DownloadUi, t: TreeUi) {
        val running = d is DownloadUi.Running
        showPendingDialog() // dialog yang belum diputuskan sebelum layar dibuat ulang

        // sekali per hasil Cek: buka halaman web untuk melewati verifikasi TeraBox
        // (penandanya di ViewModel, supaya tidak terbuka dua kali saat layar diputar)
        if (vm.claimWebLaunch(c)) {
            val raw = linkInput.text.toString().trim()
            val url = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"
            webFetch.launch(Intent(this, WebFetchActivity::class.java).putExtra("url", url))
        }

        // lanjutan dari zip lama yang menunggu Cek link-nya (tanpa user Cek dan memilih file sendiri)
        vm.pendingResume?.let { req ->
            when {
                c.info != null && !c.loading -> {
                    vm.pendingResume = null
                    if (Sessions.sameLink(req.session.link, vm.currentLink)) finishAutoResume(req)
                }
                c.error != null && !c.needsWeb && !c.loading -> vm.pendingResume = null // Cek gagal: pesannya sudah tampil
            }
        }

        checkBusy.show(c.loading)
        btnCheck.isEnabled = !c.loading && !running
        btnPaste.isEnabled = !running
        btnHistory.isEnabled = !running
        if (d is DownloadUi.Finished && !running) {
            // sekali saja: dikosongkan dulu supaya render berikutnya tidak memunculkan dialog dobel
            DownloadHub.oldZip?.let { old ->
                DownloadHub.oldZip = null
                val fresh = DownloadHub.newZip
                DownloadHub.newZip = null
                handleOldZip(old, fresh)
            }
        }
        val retry = (d as? DownloadUi.Finished)?.retry
        val showRetry = retry != null && !running && !c.loading
        btnRetry.show(showRetry)
        retryHint.show(showRetry)
        // melanjutkan dari zip lama hanya untuk mode zip (mode folder otomatis melanjutkan file .part)
        btnResumeZip.show(!running && !c.loading && !checkToFolder.isChecked)
        if (retry != null) {
            btnRetry.text = getString(R.string.btn_retry, retry.failed.size)
            retryHint.setText(if (retry.folder) R.string.retry_hint_folder else R.string.retry_hint)
        }
        btnLogin.isEnabled = !running
        checkWifiOnly.isEnabled = !running
        checkAutoDelete.isEnabled = !running
        checkKeepFolders.isEnabled = !running
        checkToFolder.isEnabled = !running
        linkInput.isEnabled = !running

        val info = c.info
        // daftar disembunyikan saat unduhan berjalan: pilihan tidak bisa diubah, ruang untuk progres
        resultCard.show(info != null && !running)
        if (info != null && info !== shownInfo) {
            shownInfo = info
            // hasil Cek baru: kosongkan kolom cari (kecuali pencarian yang masih aktif saat activity dibuat ulang)
            if (!t.searching) searchInput.setText("")
            fillResult(info)
        }
        adapter.submitList(t.rows)
        val summary = getString(
            R.string.selected_fmt,
            t.selectedCount,
            t.totalCount,
            formatSize(t.selectedBytes),
            formatSize(t.totalBytes),
        )
        resultSummary.text = if (t.searching) getString(R.string.summary_match, summary, t.visibleCount) else summary
        for ((kind, chip) in chips) {
            val n = t.kindCounts[kind] ?: 0
            chip.show(n > 0)
            chip.text = getString(R.string.kind_chip_fmt, getString(kindLabel(kind)), n)
            chip.isChecked = kind in t.kindAllSelected
        }
        checkAll.checkedState = when (t.allState) {
            CHECK_ALL -> MaterialCheckBox.STATE_CHECKED
            CHECK_SOME -> MaterialCheckBox.STATE_INDETERMINATE
            else -> MaterialCheckBox.STATE_UNCHECKED
        }

        btnDownload.isEnabled = running || (info != null && !c.loading && t.selectedCount > 0)
        btnDownload.text = when {
            running -> getString(R.string.btn_cancel)
            info == null -> getString(R.string.btn_download)
            t.selectedCount > 0 -> getString(R.string.btn_download_sel, t.selectedCount, formatSize(t.selectedBytes))
            else -> getString(R.string.btn_download_none)
        }

        progressCard.show(running)
        if (d is DownloadUi.Running) fillProgress(d.progress, d.speedBps, d.paused)

        var message: String? = null
        var detail: String? = null
        var isError = false
        // needsWeb: error ditahan, WebView sedang/akan dibuka; baru tampil kalau WebView ditutup tanpa hasil
        if (c.error != null && !c.needsWeb) {
            message = c.error
            detail = c.detail
            isError = true
        } else {
            when (d) {
                is DownloadUi.Finished -> {
                    message = if (d.failed == 0) {
                        getString(
                            when {
                                d.toFolder -> R.string.msg_done_folder
                                d.merged -> R.string.msg_done_merged
                                else -> R.string.msg_done
                            },
                            d.total,
                        )
                    } else {
                        getString(if (d.toFolder) R.string.msg_done_failed_folder else R.string.msg_done_failed, d.failed)
                    }
                    // alasan gagal per file (maksimal 5 baris), supaya kelihatan kenapa tanpa membuka zip
                    val why = d.retry?.failed?.take(5)?.joinToString("\n") { it.label() }
                    if (!why.isNullOrEmpty()) detail = getString(R.string.detail_fmt, why)
                }
                is DownloadUi.Failed -> {
                    message = d.message
                    detail = d.detail
                    isError = true
                }
                is DownloadUi.Cancelled -> message = getString(if (d.toFolder) R.string.msg_cancelled_folder else R.string.msg_cancelled)
                else -> {}
            }
        }
        messageText.show(message != null)
        messageText.text = message.orEmpty()
        messageText.setTextColor(
            MaterialColors.getColor(
                messageText,
                if (isError) com.google.android.material.R.attr.colorError
                else com.google.android.material.R.attr.colorOnSurface,
            ),
        )
        detailText.show(detail != null)
        detailText.text = detail.orEmpty()

        applySearchMode()
    }

    private fun kindLabel(kind: FileKind): Int = when (kind) {
        FileKind.VIDEO -> R.string.kind_video
        FileKind.PHOTO -> R.string.kind_photo
        FileKind.AUDIO -> R.string.kind_audio
        FileKind.DOC -> R.string.kind_doc
    }

    private fun fillResult(info: ShareInfo) {
        resultTitle.text = shareName(info).ifEmpty { getString(R.string.untitled) }
    }

    private fun fillProgress(p: ZipProgress, speedBps: Long, paused: Boolean) {
        btnPause.show(p.index != 0) // Jeda hanya bermakna setelah unduhan file dimulai
        btnPause.setText(if (paused) R.string.btn_resume else R.string.btn_pause)
        if (p.index == 0) {
            progressTitle.text = getString(R.string.progress_prepare)
            progressSpeed.show(false)
            progressFile.text = p.name // fase menyalin zip lama: nama file yang sedang disalin
            if (p.fileTotal > 0) {
                // menyalin entry yang ukurannya diketahui: tampilkan kemajuannya
                progressBar.isIndeterminate = false
                progressBar.setProgress(p.overallPercent, false)
                progressOverall.text = getString(
                    R.string.progress_overall,
                    p.overallPercent,
                    formatSize(p.overallBytes),
                    formatSize(p.overallTotal),
                )
                progressDetail.text = getString(
                    R.string.progress_file_detail,
                    p.filePercent,
                    formatSize(p.fileBytes),
                    formatSize(p.fileTotal),
                )
            } else {
                progressBar.isIndeterminate = true
                progressOverall.text = ""
                progressDetail.text = ""
            }
            return
        }
        progressBar.isIndeterminate = false
        progressBar.setProgress(p.overallPercent, false)
        progressTitle.text = getString(R.string.progress_title, p.index, p.total)
        progressOverall.text = getString(
            R.string.progress_overall,
            p.overallPercent,
            formatSize(p.overallBytes),
            formatSize(p.overallTotal),
        )
        val speedText = if (paused) null else speedEtaText(this, p, speedBps)
        progressSpeed.show(speedText != null)
        progressSpeed.text = speedText.orEmpty()
        progressFile.text = p.name
        progressDetail.text = getString(
            R.string.progress_file_detail,
            p.filePercent,
            formatSize(p.fileBytes),
            formatSize(p.fileTotal),
        )
    }

    /**
     * Nama share untuk judul dan nama zip. Kadang "title" dari TeraBox ternyata nama salah satu file
     * (mis. "002.mp4" untuk share berisi 184 file); kalau begitu pakai nama folder teratas, bukan nama file itu.
     */
    private fun shareName(info: ShareInfo): String {
        val t = info.title.trim('/').substringAfterLast('/')
        val titleIsAFile = t.isNotEmpty() && info.files.size > 1 && info.files.any { it.name == t }
        if (t.isNotEmpty() && !titleIsAFile) return t
        val tops = info.files
            .map { it.path.replace('\\', '/').trim('/') }
            .filter { it.contains('/') }
            .map { it.substringBefore('/') }
            .toSet()
        val allInFolders = info.files.all { it.path.replace('\\', '/').trim('/').contains('/') }
        return if (tops.size == 1 && allInFolders) tops.first() else ""
    }

    private fun zipFileName(info: ShareInfo): String {
        val base = shareName(info)
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim()
            .ifEmpty { "terabox" }
        return "$base.zip"
    }

    /** Nama file di [uri] menurut penyedia dokumen, atau null kalau tidak bisa dibaca. */
    private fun displayNameOf(uri: android.net.Uri): String? = try {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    /** Nama usulan zip gabungan: nama zip lama + " (lengkap)". Nama bisa diubah user di pemilih lokasi. */
    private fun retryZipName(source: android.net.Uri): String {
        val base = (displayNameOf(source) ?: "terabox.zip").removeSuffix(".zip").removeSuffix(" (lengkap)")
        return "$base (lengkap).zip"
    }

    /**
     * Zip gabungan sudah jadi, jadi zip lama tinggal makan ruang. Kalau user memilih hapus otomatis dan zip baru
     * ukurannya masuk akal (tidak lebih kecil dari zip lama), langsung dihapus; selain itu ditanya dulu.
     */
    private fun handleOldZip(old: android.net.Uri, fresh: android.net.Uri?) {
        val safe = fresh != null && sizeOf(fresh).let { n -> n > 0 && n + 64L * 1024 >= sizeOf(old) }
        if (Prefs.autoDeleteOldZip(this) && safe) deleteOldZip(old) else offer(PendingDialog.OldZip(old))
    }

    private fun deleteOldZip(old: android.net.Uri) {
        val ok = try {
            DocumentsContract.deleteDocument(contentResolver, old)
        } catch (_: Exception) {
            false
        }
        if (ok) Sessions.remove(this, old.toString())
        Toast.makeText(this, if (ok) R.string.old_zip_deleted else R.string.old_zip_fail, Toast.LENGTH_LONG).show()
    }

    // ---------- dialog yang selamat dari recreate Activity ----------

    /** Pasang [d] sebagai dialog tertunda (disimpan di ViewModel) dan tampilkan. */
    private fun offer(d: PendingDialog) {
        vm.pendingDialog = d
        showPendingDialog()
    }

    /**
     * Tampilkan dialog tertunda dari ViewModel kalau belum tampil. Tombol atau batal mengosongkannya; recreate Activity
     * hanya menutup tampilannya, jadi layar baru menampilkannya lagi lewat [render].
     */
    private fun showPendingDialog() {
        val d = vm.pendingDialog ?: return
        if (shownFor === d) return
        shownFor = d
        val done = { vm.pendingDialog = null }
        shownDialog = when (d) {
            is PendingDialog.OldZip -> {
                // nama dan ukuran supaya jelas apa yang dihapus
                val name = displayNameOf(d.old) ?: getString(R.string.old_zip_unnamed)
                val size = sizeOf(d.old)
                val label = if (size > 0) "$name (${formatSize(size)})" else name
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.old_zip_title)
                    .setMessage(getString(R.string.old_zip_msg, label))
                    .setPositiveButton(R.string.old_zip_delete) { _, _ ->
                        done()
                        deleteOldZip(d.old)
                    }
                    .setNeutralButton(R.string.old_zip_always) { _, _ ->
                        done()
                        checkAutoDelete.isChecked = true // pendengar checkbox ikut menyimpan setelannya
                        deleteOldZip(d.old)
                    }
                    .setNegativeButton(R.string.old_zip_keep) { _, _ -> done() }
                    .setOnCancelListener { done() }
                    .show()
            }
            is PendingDialog.Space -> {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.space_title)
                    .setMessage(getString(R.string.space_msg, formatSize(d.needed), formatSize(d.free)))
                    .setNegativeButton(R.string.btn_cancel) { _, _ ->
                        done()
                        discardEmptyZip(d.uri)
                    }
                    .setPositiveButton(R.string.space_continue) { _, _ ->
                        done()
                        beginDownload(d.uri, d.info, d.retry)
                    }
                    .setOnCancelListener {
                        done()
                        discardEmptyZip(d.uri)
                    }
                    .show()
            }
            is PendingDialog.Wifi -> {
                // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
                val cancelled = {
                    done()
                    if (!d.toFolder) discardEmptyZip(d.uri)
                }
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.wifi_title)
                    .setMessage(R.string.wifi_msg)
                    .setPositiveButton(R.string.wifi_wait) { _, _ ->
                        done()
                        launchDownload(d.uri, d.info, true, d.retry, d.toFolder, d.items)
                    }
                    .setNeutralButton(R.string.wifi_continue) { _, _ ->
                        done()
                        launchDownload(d.uri, d.info, false, d.retry, d.toFolder, d.items)
                    }
                    .setNegativeButton(R.string.btn_cancel) { _, _ -> cancelled() }
                    .setOnCancelListener { cancelled() }
                    .show()
            }
            is PendingDialog.Structure -> {
                val state = { on: Boolean -> getString(if (on) R.string.structure_on else R.string.structure_off) }
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.structure_title)
                    .setMessage(getString(R.string.structure_msg, state(!d.keep), state(d.keep)))
                    .setPositiveButton(R.string.structure_use_zip) { _, _ ->
                        done()
                        checkKeepFolders.isChecked = !d.keep // pendengar checkbox ikut menyimpan setelannya
                        resumeWithPlan(d.old, d.other)
                    }
                    .setNegativeButton(R.string.structure_keep_now) { _, _ ->
                        done()
                        resumeWithPlan(d.old, d.current)
                    }
                    .setNeutralButton(R.string.btn_cancel) { _, _ -> done() }
                    .setOnCancelListener { done() }
                    .show()
            }
            // dialog khusus layar Compose (ViewModel UI lama tidak pernah memasangnya)
            else -> null
        }
    }

    override fun onDestroy() {
        // hanya menutup tampilan (tidak memanggil batal): isinya tetap di ViewModel dan tampil lagi di layar yang baru
        shownDialog?.dismiss()
        shownDialog = null
        super.onDestroy()
    }

    /** Ukuran file di [uri], atau 0 kalau tidak bisa dibaca. */
    private fun sizeOf(uri: android.net.Uri): Long = try {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }

    override fun onResume() {
        super.onResume()
        statusText.setText(
            if (CookieStore.load(this).isNotEmpty()) R.string.login_ok else R.string.login_no,
        )
    }

    private fun View.show(visible: Boolean) {
        visibility = if (visible) View.VISIBLE else View.GONE
    }
}
