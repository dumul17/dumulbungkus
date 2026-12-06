package app.dumulbungkus

import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pemutar offline (Fase 6, versi pertama): memutar video/audio lokal (Uri `content://` dari folder unduhan) dengan
 * Media3/ExoPlayer. Menerima satu file atau daftar file (isi satu folder); selesai satu, lanjut ke berikutnya.
 *
 * - Gestur: geser vertikal di separuh kiri = kecerahan, separuh kanan = volume, geser horizontal = seek (diterapkan
 *   saat jari diangkat; satu lebar layar = paling banyak 3 menit).
 * - Lanjut dari posisi terakhir per file (pref sendiri, `player_prefs`); dihapus kalau file selesai ditonton.
 * - Subtitle: `.srt`/`.vtt`/`.ass` di folder yang sama dipasang otomatis (dicarikan oleh tab Berkas (`BerkasScreen`)).
 * - Picture-in-picture (Android 8+): tombol PiP saat kontrol tampil, dan otomatis saat tombol Home ditekan ketika
 *   video sedang diputar.
 * - Tanpa layanan latar: pemutar dilepas saat layar tidak terlihat (onStop); file ke berapa, posisi, dan status putar
 *   disimpan di `savedInstanceState` supaya lanjut dari titik yang sama kalau Activity dibuat ulang.
 */
class PlayerActivity : ComponentActivity() {

    private enum class Mode { NONE, SEEK, BRIGHT, VOLUME }

    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private lateinit var overlay: TextView
    private lateinit var topBar: LinearLayout
    private lateinit var barsBtn: TextView
    private lateinit var openBtn: TextView
    private lateinit var pipBtn: TextView
    private lateinit var barsCtl: WindowInsetsControllerCompat
    private var barsShown = false // bar sistem (status + navigasi) tampil terus; bawaan: layar penuh
    private lateinit var audio: AudioManager
    private val hideOverlay = Runnable { overlay.visibility = View.GONE }

    private var resumeIdx = 0
    private var resumePos = 0L
    private var resumePlay = true
    private var lookedUp = false // posisi tersimpan hanya dicari sekali, saat pertama dibuka
    private var hasVideo = false
    private var curUri: Uri? = null
    private var softwareFirst = false // setelah dekoder hardware gagal saat memutar: dekoder software didahulukan

    // keadaan gestur yang sedang berjalan
    private var mode = Mode.NONE
    private var gStartPos = 0L
    private var gFullMs = 1L
    private var gTarget = 0L
    private var gStartLevel = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC

        view = PlayerView(this).apply { setBackgroundColor(Color.BLACK) }
        overlay = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            visibility = View.GONE
        }
        barsShown = Progress.bars(this)
        val backBtn = chip(getString(R.string.player_back)) { finish() }
        barsBtn = chip("") {
            barsShown = !barsShown
            Progress.setBars(this, barsShown)
            applyBars()
        }
        openBtn = chip(getString(R.string.player_open_with)) { openWithOther() }.apply { visibility = View.GONE }
        pipBtn = chip(getString(R.string.player_pip)) { enterPip() }.apply { visibility = View.GONE }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE // muncul bersama kontrol
            addView(backBtn)
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) // pengisi
            for (b in listOf(openBtn, barsBtn, pipBtn)) {
                addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
            }
        }
        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(
            overlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        root.addView(
            topBar,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP),
        )
        setContentView(root)

        // tombol Kembali, Bar sistem, PiP ikut kontrol: ketuk layar untuk memunculkan, tanpa perlu geser dari tepi
        view.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { v ->
                topBar.visibility = if (v == View.VISIBLE) View.VISIBLE else View.GONE
            },
        )
        val detector = GestureDetector(this, gestureListener)
        view.setOnTouchListener { _, ev ->
            detector.onTouchEvent(ev)
            val active = mode != Mode.NONE
            if (active && (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL)) {
                finishGesture(ev.actionMasked == MotionEvent.ACTION_UP)
            }
            active // selama gestur berjalan, ketukan tidak diteruskan ke kontrol bawaan
        }

        // layar penuh (bawaan): bilah sistem disembunyikan, muncul sebentar kalau digeser dari tepi; tombol "Bar
        // sistem" di atas membuatnya tampil terus. Tepi layar dipakai sebagai bantalan supaya tidak tertutup bilah.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        barsCtl = WindowInsetsControllerCompat(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        applyBars()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val mask = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val now = insets.getInsets(mask) // bilah yang sedang terlihat
            val fixed = insets.getInsetsIgnoringVisibility(mask) // tetap, supaya tombol atas tidak melompat
            view.setPadding(now.left, now.top, now.right, now.bottom)
            topBar.setPadding(fixed.left + dp(8), fixed.top + dp(8), fixed.right + dp(8), 0)
            insets
        }
        resumeIdx = intent?.getIntExtra(EXTRA_INDEX, 0) ?: 0
        if (savedInstanceState != null) {
            lookedUp = true
            resumeIdx = savedInstanceState.getInt(KEY_IDX, resumeIdx)
            resumePos = savedInstanceState.getLong(KEY_POS, 0L)
            resumePlay = savedInstanceState.getBoolean(KEY_PLAY, true)
        }
    }

    override fun onStart() {
        super.onStart()
        startPlayer()
    }

    /** Membuat pemutar dari Intent dan keadaan lanjut (indeks, posisi, status putar); dipakai juga untuk mencoba ulang. */
    private fun startPlayer() {
        val uris = ArrayList<Uri>()
        intent?.clipData?.let { clip ->
            for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { uris.add(it) }
        }
        if (uris.isEmpty()) intent?.data?.let { uris.add(it) }
        if (uris.isEmpty()) {
            Toast.makeText(this, R.string.player_no_file, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val subs = intent?.getStringArrayExtra(EXTRA_SUBS)
        val idx = resumeIdx.coerceIn(0, uris.lastIndex)
        var startPos = if (resumePos > 0L) resumePos else C.TIME_UNSET
        if (!lookedUp) {
            lookedUp = true
            val saved = Progress.get(this, uris[idx])
            if (saved > 0L) {
                startPos = saved
                flash(getString(R.string.player_resume, fmt(saved)), 2500L)
            }
        }

        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true).setMediaCodecSelector(codecSelector()))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true, // fokus audio: berhenti kalau ada panggilan atau app musik lain
            )
            .setHandleAudioBecomingNoisy(true) // jeda saat earphone dicabut
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // dekoder hardware HP ini dibatasi (HEVC sampai 1080p30, bitrate 20 Mbps) dan bisa gagal di tengah jalan
                // (ERROR_CODE_DECODING_FAILED), yang tidak ditangani fallback dekoder bawaan media3: coba sekali lagi
                // dengan dekoder software
                if (!softwareFirst && isDecoderError(error)) {
                    view.post { retryWithSoftware() }
                    return
                }
                // tampilkan kode galat (membantu mencari penyebab) dan tawarkan app lain
                openBtn.visibility = View.VISIBLE
                view.showController()
                Toast.makeText(
                    this@PlayerActivity,
                    getString(R.string.player_error_code, error.errorCodeName),
                    Toast.LENGTH_LONG,
                ).show()
            }

            override fun onTracksChanged(tracks: Tracks) {
                // file audio: tidak ada gambar, jadi kontrol tetap tampil
                hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                pipBtn.visibility = if (hasVideo && Build.VERSION.SDK_INT >= 26) View.VISIBLE else View.GONE
                view.controllerShowTimeoutMs = if (hasVideo) 3000 else 0
                view.controllerHideOnTouch = hasVideo
                if (!hasVideo) view.showController()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // pindah sendiri ke file berikutnya = file sebelumnya sudah selesai ditonton
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) curUri?.let { Progress.forget(this@PlayerActivity, it) }
                curUri = mediaItem?.localConfiguration?.uri
                openBtn.visibility = View.GONE
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) curUri?.let { Progress.forget(this@PlayerActivity, it) }
            }
        })
        view.player = p
        p.setMediaItems(uris.mapIndexed { k, u -> buildItem(u, subs?.getOrNull(k)) }, idx, startPos)
        p.playWhenReady = resumePlay
        p.prepare()
        player = p
    }

    override fun onStop() {
        super.onStop()
        releasePlayer()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        view.useController = !isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            overlay.visibility = View.GONE
            topBar.visibility = View.GONE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        remember()
        outState.putInt(KEY_IDX, resumeIdx)
        outState.putLong(KEY_POS, resumePos)
        outState.putBoolean(KEY_PLAY, resumePlay)
    }

    private fun remember() {
        player?.let {
            resumeIdx = it.currentMediaItemIndex
            resumePos = it.currentPosition
            resumePlay = it.playWhenReady
        }
    }

    private fun releasePlayer() {
        remember()
        player?.let { p ->
            p.currentMediaItem?.localConfiguration?.uri?.let { Progress.put(this, it, p.currentPosition, p.duration) }
            p.release()
        }
        player = null
        view.player = null
    }

    private fun buildItem(u: Uri, sub: String?): MediaItem {
        val b = MediaItem.Builder().setUri(u)
        // format "ext|uri" dari BerkasScreen
        val parts = sub?.split("|", limit = 2)
        if (parts != null && parts.size == 2 && parts[1].isNotEmpty()) {
            val mime = when (parts[0]) {
                "vtt" -> MimeTypes.TEXT_VTT
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            b.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(parts[1]))
                        .setMimeType(mime)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build(),
                ),
            )
        }
        return b.build()
    }

    // ---- gestur ----

    private val gestureListener = object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            mode = Mode.NONE
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            val p = player ?: return false
            if (e1 == null || e2.pointerCount > 1 || inPip()) return false
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            if (w <= 0f || h <= 0f) return false
            if (mode == Mode.NONE) {
                // sentuhan di tepi atas/bawah dibiarkan (bilah sistem dan gestur navigasi)
                if (e1.y < h * 0.08f || e1.y > h * 0.92f) return false
                if (abs(e2.x - e1.x) > abs(e2.y - e1.y)) {
                    val d = p.duration
                    if (d == C.TIME_UNSET || d <= 0L) return false
                    mode = Mode.SEEK
                    gStartPos = p.currentPosition
                    gFullMs = min(d, 180_000L)
                } else if (e1.x < w / 2f) {
                    mode = Mode.BRIGHT
                    gStartLevel = currentBrightness()
                } else {
                    mode = Mode.VOLUME
                    gStartLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                }
            }
            when (mode) {
                Mode.SEEK -> {
                    val d = p.duration
                    val delta = ((e2.x - e1.x) / w * gFullMs).toLong()
                    gTarget = (gStartPos + delta).coerceIn(0L, if (d > 0L) d else Long.MAX_VALUE)
                    val moved = gTarget - gStartPos
                    showOverlay("${fmt(gTarget)} / ${fmt(d)}\n${if (moved >= 0L) "+" else "-"}${fmt(abs(moved))}")
                }
                Mode.BRIGHT -> {
                    val v = (gStartLevel + (e1.y - e2.y) / h).coerceIn(0.01f, 1f)
                    val lp = window.attributes
                    lp.screenBrightness = v
                    window.attributes = lp
                    showOverlay(getString(R.string.player_bright, (v * 100f).roundToInt()))
                }
                Mode.VOLUME -> {
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val v = (gStartLevel + (e1.y - e2.y) / h * max).coerceIn(0f, max.toFloat())
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.roundToInt(), 0)
                    showOverlay(getString(R.string.player_volume, if (max > 0) (v / max * 100f).roundToInt() else 0))
                }
                Mode.NONE -> {}
            }
            return true
        }
    }

    private fun finishGesture(apply: Boolean) {
        if (apply && mode == Mode.SEEK) player?.seekTo(gTarget)
        mode = Mode.NONE
        overlay.removeCallbacks(hideOverlay)
        overlay.postDelayed(hideOverlay, 500L)
    }

    private fun currentBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Exception) {
            0.5f
        }
    }

    private fun showOverlay(text: String) {
        overlay.removeCallbacks(hideOverlay)
        overlay.text = text
        overlay.visibility = View.VISIBLE
    }

    private fun flash(text: String, ms: Long) {
        showOverlay(text)
        overlay.postDelayed(hideOverlay, ms)
    }

    // ---- picture-in-picture ----

    private fun inPip(): Boolean = Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < 26 || !hasVideo) return
        val vs = player?.videoSize
        val ratio = if (vs != null && vs.width > 0 && vs.height > 0) vs.width.toFloat() / vs.height else 16f / 9f
        val r = ratio.coerceIn(0.5f, 2.3f) // di luar kisaran ini sistem menolak
        try {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational((r * 1000f).toInt(), 1000)).build(),
            )
        } catch (e: Exception) {
            // perangkat atau pengaturan tidak mengizinkan PiP: abaikan
        }
    }

    // ---- dekoder software ----

    /** Urutan dekoder: bawaan media3 (hardware dulu), atau software dulu (c2.android.*, OMX.google.*) setelah hardware gagal. */
    private fun codecSelector(): MediaCodecSelector =
        if (!softwareFirst) {
            MediaCodecSelector.DEFAULT
        } else {
            MediaCodecSelector { mimeType, secure, tunneling ->
                MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling).sortedBy { !it.softwareOnly }
            }
        }

    private fun isDecoderError(e: PlaybackException): Boolean = when (e.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        -> true
        else -> false
    }

    /** Bangun ulang pemutar dengan dekoder software didahulukan, lanjut dari file dan posisi yang sama (sekali per sesi). */
    private fun retryWithSoftware() {
        if (softwareFirst || isFinishing || isDestroyed) return
        softwareFirst = true
        remember() // indeks, posisi, status putar; tidak lewat releasePlayer() supaya posisi tersimpan tidak terhapus
        player?.release()
        player = null
        view.player = null
        resumePlay = true
        flash(getString(R.string.player_try_software), 3000L)
        startPlayer()
    }

    // ---- bar sistem dan app lain ----

    private fun applyBars() {
        if (barsShown) barsCtl.show(WindowInsetsCompat.Type.systemBars()) else barsCtl.hide(WindowInsetsCompat.Type.systemBars())
        barsBtn.text = getString(if (barsShown) R.string.player_bars_hide else R.string.player_bars_show)
    }

    /** File yang tidak bisa diputar di sini (format atau dekoder): serahkan ke app lain lewat "Buka dengan". */
    private fun openWithOther() {
        val uri = curUri ?: intent?.data ?: return
        try {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, null))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
        }
    }

    // ---- util ----

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 14f
        setBackgroundColor(0x99000000.toInt())
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { onClick() }
    }

    private fun dp(n: Int): Int = (n * resources.displayMetrics.density).toInt()

    private fun fmt(ms: Long): String {
        val s = ms.coerceAtLeast(0L) / 1000L
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val sec = s % 60L
        return if (h > 0L) String.format("%d:%02d:%02d", h, m, sec) else String.format("%02d:%02d", m, sec)
    }

    /** Posisi terakhir per file (kunci = Uri), supaya dibuka lagi lanjut dari situ. */
    private object Progress {
        private const val FILE = "player_prefs"

        private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

        private fun key(uri: Uri) = "p:$uri"

        fun get(ctx: Context, uri: Uri): Long = sp(ctx).getLong(key(uri), 0L)

        fun put(ctx: Context, uri: Uri, pos: Long, dur: Long) {
            val sp = sp(ctx)
            val e = sp.edit()
            // baru mulai atau hampir habis: tidak perlu diingat
            if (pos < 5_000L || (dur > 0L && pos > dur - 10_000L)) {
                e.remove(key(uri))
            } else {
                if (sp.all.size > 500) e.clear() // batas kasar supaya pref tidak membengkak
                e.putLong(key(uri), pos)
            }
            e.apply()
        }

        fun forget(ctx: Context, uri: Uri) {
            sp(ctx).edit().remove(key(uri)).apply()
        }

        fun bars(ctx: Context): Boolean = sp(ctx).getBoolean("bars", false)

        fun setBars(ctx: Context, shown: Boolean) {
            sp(ctx).edit().putBoolean("bars", shown).apply()
        }
    }

    companion object {
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_SUBS = "subs"
        private const val KEY_IDX = "idx"
        private const val KEY_POS = "pos"
        private const val KEY_PLAY = "play"

        /** Putar satu file. */
        fun open(ctx: Context, uri: Uri) = open(ctx, listOf(uri), 0)

        /**
         * Putar [uris] mulai dari urutan ke-[index]; izin baca ikut diteruskan ke Activity pemutar. [subs] sejajar
         * dengan [uris]: "ext|uri" untuk file subtitle pasangannya, atau string kosong kalau tidak ada.
         */
        fun open(ctx: Context, uris: List<Uri>, index: Int, subs: List<String> = emptyList()) {
            if (uris.isEmpty()) return
            val at = index.coerceIn(0, uris.lastIndex)
            val clip = ClipData.newRawUri("", uris[0])
            for (k in 1 until uris.size) clip.addItem(ClipData.Item(uris[k]))
            val i = Intent(ctx, PlayerActivity::class.java).apply {
                data = uris[at]
                clipData = clip
                putExtra(EXTRA_INDEX, at)
                if (subs.any { it.isNotEmpty() }) putExtra(EXTRA_SUBS, subs.toTypedArray())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i)
        }
    }
}
