package app.dumulbungkus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Teks progres untuk Cek yang lama (mis. Drive: membaca folder, mengukur ukuran). Kosong = tidak ada. */
object CheckProgress {
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text

    fun set(value: String) {
        _text.value = value
    }
}
