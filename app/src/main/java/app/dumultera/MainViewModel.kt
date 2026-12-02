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
)

/** Menyimpan hasil Cek, jadi tidak hilang saat layar diputar. */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val extractor = TeraBoxExtractor { CookieStore.load(getApplication<Application>()) }

    private val _check = MutableStateFlow(CheckUi())
    val check: StateFlow<CheckUi> = _check

    fun check(url: String) {
        if (_check.value.loading) return
        _check.value = CheckUi(loading = true)
        viewModelScope.launch {
            _check.value = try {
                CheckUi(info = extractor.getData(url))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val f = ErrorMessages.from(getApplication<Application>(), e)
                CheckUi(error = f.message, detail = f.detail)
            }
        }
    }
}
