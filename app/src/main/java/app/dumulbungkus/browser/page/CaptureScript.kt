package app.dumulbungkus.browser.page

import android.webkit.WebView
import androidx.webkit.WebViewFeature
import app.dumulbungkus.script.BridgeEntry
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import app.dumulbungkus.vault.CaptureCandidate
import app.dumulbungkus.vault.CapturePayload
import app.dumulbungkus.vault.VaultOrigin

/**
 * v0.36.400 (password manager, batch 5 capture): menangkap kredensial saat user login, untuk ditawarkan disimpan ke vault
 * lewat prompt native ([app.dumulbungkus.browser.shell.CapturePrompt]). TIDAK PERNAH simpan otomatis dan tidak ada autofill
 * di sini (itu batch 6).
 *
 * Keputusan keamanan sadar batch ini: jembatan `dumulVault` berorigin `"*"` (nama ketiga di [BridgeEntry.WIDE_ALLOWED]),
 * karena situs login mana pun harus bisa mengirim. Konsekuensinya setiap situs dan setiap iframe bisa memanggil
 * `window.dumulVault.postMessage(...)` langsung, melewati skrip di bawah — guard `window.top` di JS hanya hemat kerja,
 * bukan keamanan. Yang menjaga hanya validasi native di listener ini:
 * - `isMainFrame=false` dibuang tanpa kecuali (iframe login lintas situs tidak pernah ditangkap);
 * - origin HANYA `sourceOrigin` dari WebView, dikanonkan [VaultOrigin.of] (https persis; http/skema lain gugur);
 *   klaim origin di payload tidak pernah dibaca (payload bahkan tidak membawanya);
 * - payload dibatasi dan di-parse ketat ([CapturePayload]); sisanya keputusan user di prompt native.
 * Jembatannya SATU ARAH: parameter balasan listener dibuang, tidak ada perintah daftar/cek entri, jadi halaman tidak bisa
 * mengenumerasi vault atau menebak user punya akun di situs itu (tidak ada oracle keberadaan). Dikunci pagar sumber
 * `CaptureBoundaryTest`.
 *
 * Listener tidak menangkap activity/tab/penyamaran saat install: WebView hidup lebih lama dari activity pembuatnya
 * (titipan/parkir), jadi keadaan dibaca saat pesan tiba lewat [host] yang dipasang activity yang sedang tampil
 * (pola [TapPermit] AutoUnmute). Tanpa host terpasang: pesan dibuang.
 */
object CaptureScript {
    private const val NAME = "dumulVault"

    /**
     * Skrip deteksi form. Aturan yang dikunci uji string: guard frame teratas, semua handler `isTrusted` (skrip halaman tidak
     * bisa memicu kirim programatik yang tampak seperti login sungguhan), tidak ada listener `input` pengintip ketikan
     * (nilai dibaca hanya saat submit/klik masuk/Enter terpercaya), field tak terlihat (honeypot) dilewati, dan payload
     * tanpa origin/URL/judul — native yang menentukan origin dari `sourceOrigin`.
     */
    private val JS = """
(function () {
  if (window.top !== window || window.__dumulVaultCapture) return;
  window.__dumulVaultCapture = 1;
  var P = window.dumulVault;
  if (!P || !P.postMessage) return;
  var sent = 0, lastKey = '', lastAt = 0;
  function visible(el) {
    if (!el || el.disabled || el.type === 'hidden') return false;
    var r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    var st = window.getComputedStyle(el);
    return st.display !== 'none' && st.visibility !== 'hidden' && st.opacity !== '0';
  }
  function ac(el) { return (el.getAttribute('autocomplete') || '').toLowerCase(); }
  function inputs(scope, sel) {
    var list = scope.querySelectorAll(sel), out = [];
    for (var i = 0; i < list.length; i++) if (visible(list[i])) out.push(list[i]);
    return out;
  }
  function usernameFor(scope, pw) {
    var cands = inputs(scope, 'input');
    var i, el;
    for (i = 0; i < cands.length; i++) {
      el = cands[i];
      if (ac(el) === 'username' || ac(el) === 'email') return el.value || '';
    }
    // tanpa autocomplete: input teks/email/tel terdekat SEBELUM password dalam lingkup yang sama
    var best = '';
    for (i = 0; i < cands.length; i++) {
      el = cands[i];
      if (el === pw) break;
      var t = (el.type || 'text').toLowerCase();
      if (t === 'text' || t === 'email' || t === 'tel' || t === 'search') best = el.value || '';
    }
    return best;
  }
  function send(kind, user, pass) {
    if (kind === 'focus' || kind === 'blur') {
      try { P.postMessage(JSON.stringify({ k: kind, u: '', p: '' })); } catch (e) {}
      return;
    }
    if (sent >= 20) return;
    var key = kind + '\u0000' + user + '\u0000' + pass;
    var now = Date.now();
    if (key === lastKey && now - lastAt < 3000) return; // submit + klik + Enter untuk login yang sama = satu kiriman
    lastKey = key; lastAt = now; sent++;
    try { P.postMessage(JSON.stringify({ k: kind, u: user, p: pass })); } catch (e) {}
  }
  function collect(scope) {
    var pws = inputs(scope, 'input[type="password"]');
    var filled = [];
    for (var i = 0; i < pws.length; i++) if (pws[i].value) filled.push(pws[i]);
    if (filled.length) {
      var pw = filled[0], kind = 'login';
      for (var j = 0; j < filled.length; j++) {
        if (ac(filled[j]).indexOf('new-password') >= 0) { pw = filled[j]; kind = 'new'; break; }
      }
      if (kind === 'login' && pws.length >= 2) kind = 'new'; // dua field password tanpa autocomplete: pola daftar/ganti
      send(kind, usernameFor(scope, pw), pw.value);
      return;
    }
    // multi-langkah: belum ada password di dokumen, kirim username saja untuk pending native per tab+origin.
    // Lebih ketat dari jalur password: hanya autocomplete username/email, input email, atau teks di dalam form yang sama
    // (kotak cari di luar form tidak boleh jadi pending username).
    if (inputs(document, 'input[type="password"]').length) return;
    var cands = inputs(scope, 'input'), user = '';
    for (var k = 0; k < cands.length; k++) {
      var el2 = cands[k], t2 = (el2.type || 'text').toLowerCase();
      if (ac(el2) === 'username' || ac(el2) === 'email' || t2 === 'email') { user = el2.value || ''; break; }
      if (scope !== document && (t2 === 'text' || t2 === 'tel')) user = el2.value || '';
    }
    if (user) send('user', user, '');
  }
  function scopeOf(el) {
    if (el && el.closest) { var f = el.closest('form'); if (f) return f; }
    return document;
  }
  function targetOf(e) {
    var path = e.composedPath ? e.composedPath() : null;
    return (path && path[0]) || e.target;
  }
  document.addEventListener('submit', function (e) {
    if (!e.isTrusted) return;
    collect(e.target && e.target.querySelectorAll ? e.target : document);
  }, true);
  var LOGIN_TEXT = /(masuk|login|log in|sign in|daftar|register|sign up|buat akun|lanjut|continue|next|berikutnya)/i;
  document.addEventListener('click', function (e) {
    if (!e.isTrusted) return;
    var el = targetOf(e);
    var btn = el && el.closest ? el.closest('button,input[type="submit"],input[type="image"],[role="button"]') : null;
    if (!btn || !visible(btn)) return;
    var type = (btn.getAttribute('type') || '').toLowerCase();
    var inForm = !!(btn.closest && btn.closest('form'));
    var submitLike = type === 'submit' || type === 'image' || (inForm && type === '' && btn.tagName === 'BUTTON');
    if (!submitLike) {
      // SPA tanpa form: hanya tombol yang teksnya jelas masuk/daftar/lanjut, supaya tombol "lihat password" dsb. tidak memicu
      var text = (btn.innerText || btn.value || btn.getAttribute('aria-label') || '').trim();
      if (text.length > 40 || !LOGIN_TEXT.test(text)) return;
    }
    collect(scopeOf(btn));
  }, true);
  // v0.36.407: sinyal fokus field login buat bar native "Isi password". Hanya sinyal: tanpa nilai field, tanpa tahu
  // vault punya entri apa (bar-nya netral; ketuk user baru unlock/pemilih). Halaman bisa memalsukan pesan ini lewat
  // jembatan, jadi hasil terburuknya hanya bar non-modal berkedip, ditahan rem transisi native.
  function loginField(el) {
    if (!el || el.tagName !== 'INPUT' || el.readOnly || !visible(el)) return false;
    if (el.getRootNode && el.getRootNode() !== document) return false; // shadow DOM tidak bisa diisi probe/isi
    var t = (el.type || '').toLowerCase(), a = ac(el), toks = a.split(/\s+/);
    if (t === 'password') return toks.indexOf('new-password') < 0 && toks.indexOf('one-time-code') < 0;
    return t === 'email' || toks.indexOf('username') >= 0 || toks.indexOf('email') >= 0;
  }
  document.addEventListener('focusin', function (e) {
    if (!e.isTrusted) return;
    if (loginField(targetOf(e))) send('focus', '', '');
  }, true);
  document.addEventListener('focusout', function (e) {
    if (!e.isTrusted) return;
    if (loginField(targetOf(e)) && !loginField(e.relatedTarget)) send('blur', '', '');
  }, true);
  document.addEventListener('keydown', function (e) {
    if (!e.isTrusted || e.key !== 'Enter') return;
    var el = targetOf(e);
    if (!el || el.tagName !== 'INPUT') return;
    var t = (el.type || '').toLowerCase();
    if (t === 'password' || t === 'text' || t === 'email' || t === 'tel') collect(scopeOf(el));
  }, true);
})();
""".trimIndent()

    /** v0.36.400: jembatan capture satu arah; `"*"` lewat keputusan sadar [BridgeEntry.WIDE_ALLOWED]. */
    internal val BRIDGE = BridgeEntry(NAME, setOf("*"))

    internal val ENTRY = ScriptEntry("vault-capture", JS, setOf("*"))

    /** Skrip yang dipasang ke halaman (untuk uji isi sebagai string). */
    internal fun script(): String = JS

    /**
     * Pemegang host capture di luar activity (pola [TapPermit]): activity yang tampil memasang handler-nya di [set],
     * melepasnya di [clear] dengan handler yang sama supaya activity lama yang hancur belakangan tidak menghapus host baru.
     * Handler menerima WebView pengirim, origin https kanonik dari `sourceOrigin`, dan kandidat ter-parse; ia yang memeriksa
     * view aktif + penyamaran + keadaan layar saat pesan tiba.
     */
    class Host {
        @Volatile private var current: ((WebView, String, CaptureCandidate) -> Unit)? = null

        fun set(h: (WebView, String, CaptureCandidate) -> Unit) {
            current = h
        }

        fun clear(h: (WebView, String, CaptureCandidate) -> Unit) {
            if (current === h) current = null
        }

        fun deliver(view: WebView, origin: String, candidate: CaptureCandidate) {
            try {
                current?.invoke(view, origin, candidate)
            } catch (_: Exception) {
            }
        }
    }

    val host = Host()

    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        ) return
        try {
            ScriptRegistry.installBridge(w, BRIDGE) { view, message, sourceOrigin, isMainFrame, _ ->
                // parameter kelima (kanal balasan) sengaja dibuang: jembatan ini satu arah, halaman tidak bisa bertanya apa pun
                if (!isMainFrame) return@installBridge
                val origin = VaultOrigin.of(sourceOrigin.toString()) ?: return@installBridge
                val data = message.data.orEmpty()
                if (data.length > CapturePayload.MAX_MESSAGE) return@installBridge
                val candidate = CapturePayload.parse(data) ?: return@installBridge
                host.deliver(view, origin, candidate)
            }
            if (!ScriptRegistry.hasBridge(w, NAME)) return // gagal pasang jembatan: jangan pasang skripnya tanpa jembatan
            ScriptRegistry.install(w, ENTRY)
        } catch (_: Exception) {
        }
    }

}
