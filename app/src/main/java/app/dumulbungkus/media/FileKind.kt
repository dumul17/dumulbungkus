package app.dumulbungkus.media

import app.dumulbungkus.extract.RemoteFile

/** Jenis file untuk pilih cepat; dikenali dari ekstensi nama file. */
enum class FileKind(private val exts: Set<String>) {
    VIDEO(setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "3gp", "mpg", "mpeg")),
    PHOTO(setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "tif", "tiff")),
    AUDIO(setOf("mp3", "m4a", "flac", "wav", "ogg", "aac", "opus", "wma")),
    DOC(setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv"));

    companion object {
        fun of(fileName: String): FileKind? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext.isEmpty()) return null
            return values().firstOrNull { ext in it.exts }
        }
    }
}

/**
 * Jenis file ini (video/foto/audio/dokumen dari ekstensi), atau null kalau tidak termasuk. v0.36.206: dinamai `fileKind`, bukan
 * `kind`: `RemoteFile.kind` sekarang anggota kelas ([MediaKind], v0.36.205) dan anggota selalu mengalahkan extension bernama sama.
 */
val RemoteFile.fileKind: FileKind?
    get() = FileKind.of(path.substringAfterLast('/'))
