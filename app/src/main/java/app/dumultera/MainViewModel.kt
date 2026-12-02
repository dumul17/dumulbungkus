package app.dumultera

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Hasil langkah "Cek": sedang memuat, berhasil (info), atau gagal (error ramah + detail teknis). */
data class CheckUi(
    val loading: Boolean = false,
    val info: ShareInfo? = null,
    val error: String? = null,
    val detail: String? = null,
    val needsWeb: Boolean = false, // TeraBox minta verifikasi: ambil daftar file lewat halaman web
)

/** Daftar baris yang terlihat + ringkasan pilihan. */
data class TreeUi(
    val rows: List<Row> = emptyList(),
    val selectedCount: Int = 0,
    val selectedBytes: Long = 0L,
    val totalCount: Int = 0,
    val totalBytes: Long = 0L,
    val allState: Int = CHECK_NONE,
)

/** Menyimpan hasil Cek dan pilihan file, jadi tidak hilang saat layar berubah. */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val extractor = TeraBoxExtractor { CookieStore.load(getApplication<Application>()) }

    private val _check = MutableStateFlow(CheckUi())
    val check: StateFlow<CheckUi> = _check

    private val _tree = MutableStateFlow(TreeUi())
    val tree: StateFlow<TreeUi> = _tree

    private var fileTree: FileTree? = null
    private var selected: Set<String> = emptySet() // path file yang dicentang
    private var expanded: Set<String> = emptySet() // path folder yang terbuka

    fun check(url: String) {
        if (_check.value.loading) return
        clearTree()
        _check.value = CheckUi(loading = true)
        viewModelScope.launch {
            _check.value = try {
                val info = extractor.getData(url)
                setInfo(info)
                CheckUi(info = info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val f = ErrorMessages.from(getApplication<Application>(), e)
                CheckUi(error = f.message, detail = f.detail, needsWeb = e is VerifyException)
            }
        }
    }

    private var webLaunchedFor: CheckUi? = null // hasil Cek yang WebView-nya sudah dibuka

    /**
     * True hanya sekali untuk tiap hasil Cek yang butuh WebView. Disimpan di sini (bukan di Activity)
     * karena Activity dibuat ulang saat layar diputar, sedangkan ViewModel tetap hidup.
     */
    fun claimWebLaunch(c: CheckUi): Boolean {
        if (!c.needsWeb || c === webLaunchedFor) return false
        webLaunchedFor = c
        return true
    }

    /** Hasil dari layar web (WebFetchActivity): tampilkan seperti hasil Cek biasa. */
    fun useWebInfo(info: ShareInfo) {
        clearTree()
        setInfo(info)
        _check.value = CheckUi(info = info)
    }

    /** WebView ditutup tanpa hasil: baru sekarang pesan verifikasi (yang disimpan sejak Cek) ditampilkan. */
    fun webFailed() {
        val c = _check.value
        if (c.needsWeb) _check.value = c.copy(needsWeb = false)
    }

    // ---------- pilihan file ----------

    fun onCheck(row: Row) {
        if (row.isFolder) toggleFolder(row.key) else toggleFile(row.key)
    }

    fun onRowClick(row: Row) {
        if (row.isFolder) toggleExpand(row.key) else toggleFile(row.key)
    }

    fun toggleAll() {
        val t = fileTree ?: return
        val all = t.root.allFiles
        selected = if (selected.size == all.size) emptySet() else all.map { it.path }.toHashSet()
        publish()
    }

    /** Info yang hanya berisi file terpilih, siap dikirim ke service. Null kalau tidak ada yang dipilih. */
    fun selectedInfo(): ShareInfo? {
        val info = _check.value.info ?: return null
        val files = info.files.filter { it.path in selected }
        if (files.isEmpty()) return null
        return info.copy(files = files)
    }

    private fun toggleFile(path: String) {
        selected = if (path in selected) selected - path else selected + path
        publish()
    }

    private fun toggleFolder(path: String) {
        val folder = fileTree?.folderByPath?.get(path) ?: return
        val paths = folder.allFiles.map { it.path }
        selected = if (paths.all { it in selected }) selected - paths.toSet() else selected + paths
        publish()
    }

    private fun toggleExpand(path: String) {
        expanded = if (path in expanded) expanded - path else expanded + path
        publish()
    }

    private fun setInfo(info: ShareInfo) {
        val t = FileTree.build(info)
        fileTree = t
        selected = info.files.map { it.path }.toHashSet()
        // share yang isinya satu folder saja: langsung dibuka supaya tidak ada klik sia-sia
        expanded = if (t.root.files.isEmpty() && t.root.folders.size == 1) {
            t.root.folders.values.map { it.path }.toSet()
        } else {
            emptySet()
        }
        publish()
    }

    private fun clearTree() {
        fileTree = null
        selected = emptySet()
        expanded = emptySet()
        publish()
    }

    private fun publish() {
        val t = fileTree
        if (t == null) {
            _tree.value = TreeUi()
            return
        }
        val all = t.root.allFiles
        val state = when {
            selected.isEmpty() -> CHECK_NONE
            selected.size == all.size -> CHECK_ALL
            else -> CHECK_SOME
        }
        _tree.value = TreeUi(
            rows = t.flatten(expanded, selected),
            selectedCount = selected.size,
            selectedBytes = all.sumOf { if (it.path in selected) it.size else 0L },
            totalCount = all.size,
            totalBytes = t.root.totalSize,
            allState = state,
        )
    }
}
