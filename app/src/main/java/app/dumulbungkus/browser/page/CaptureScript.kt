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
    for (var n = el; n && n.tagName !== 'BODY'; n = n.parentElement) {
      var st = window.getComputedStyle(n);
      // visibility sudah diwariskan computed (anak boleh visible lagi); aria-hidden leluhur sering basi sesudah modal
      if (n === el && (st.visibility === 'hidden' || attr(n, 'aria-hidden') === 'true')) return false;
      if (st.display === 'none' || st.opacity === '0') return false;
    }
    return true;
  }
  function ac(el) { return (el.getAttribute('autocomplete') || '').toLowerCase(); }
  function hasTok(el, t) { return ac(el).split(/\s+/).indexOf(t) >= 0; }
  function inputs(scope, sel) {
    var list = scope.querySelectorAll(sel), out = [];
    for (var i = 0; i < list.length; i++) if (visible(list[i])) out.push(list[i]);
    return out;
  }
  function attr(el, n) { return (el.getAttribute && el.getAttribute(n)) || ''; }
  function meta(el) {
    return (attr(el, 'name') + ' ' + attr(el, 'id') + ' ' + attr(el, 'autocomplete') + ' ' +
      attr(el, 'placeholder') + ' ' + attr(el, 'aria-label') + ' ' + attr(el, 'title') + ' ' +
      attr(el, 'class')).replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase().replace(/[_-]+/g, ' ');
  }
  function badUser(el) {
    return (el.type || '').toLowerCase() === 'search' || attr(el, 'name') === 'q' ||
      /(^|[^a-z])(search|cari|telusuri|newsletter|subscribe|subscription|coupon|kupon|promo|voucher|discount|diskon)([^a-z]|$)/.test(meta(el));
  }
  function userScore(el) {
    var t = (el.type || 'text').toLowerCase();
    if (badUser(el) || (t !== 'text' && t !== 'email' && t !== 'tel') ||
        hasTok(el, 'one-time-code') || hasTok(el, 'new-password')) return -1;
    if (hasTok(el, 'username')) return 100;
    if (/(^|[^a-z])(username|user name|userid|user id|login|akun|pengguna)([^a-z]|$)/.test(meta(el))) return 90;
    if (hasTok(el, 'email') || t === 'email') return 80;
    // "user"/"account" polos di bawah email: user_phone/user[company] tidak boleh mengalahkan field email
    if (/(^|[^a-z])(user|account)([^a-z]|$)/.test(meta(el))) return 75;
    if (/(^|[^a-z])(e mail|email)([^a-z]|$)/.test(meta(el))) return 70;
    if (!/(^|[^a-z])(otp|kode|code|verification|verifikasi|pin)([^a-z]|$)/.test(meta(el)) && (t === 'tel' ||
        /(^|[^a-z])(phone|mobile|msisdn|hp|ponsel|telepon|whatsapp|identifier|nik|nim|nis|npm)([^a-z]|$)/.test(meta(el)))) return 70;
    return 10;
  }
  function formOf(el) { return el.form || (el.closest ? el.closest('form') : null); }
  // v0.36.628: kredensial hanya ditangkap kalau tujuan submit form se-origin dengan halaman. Form di
  // halaman bank yang action/formaction-nya ke origin lain mengirim password ke sana; prompt native
  // yang menyebut origin halaman akan menyesatkan. Atribut dibaca mentah (bukan properti form.action
  // yang bisa dikelabui field bernama "action"), kosong = halaman ini sendiri. Relatif diselesaikan
  // lawan document.baseURI seperti browser: <base href> ke origin lain mengubah tujuan action relatif.
  function isSubmit(el) {
    var t = (el.getAttribute('type') || '').toLowerCase();
    return t === 'submit' || t === 'image' || (el.tagName === 'BUTTON' && t !== 'button' && t !== 'reset');
  }
  function actionOk(form, submitter, implicit) {
    var raw = submitter && submitter.getAttribute ? submitter.getAttribute('formaction') : null;
    // v0.36.632/636: submit implisit HANYA Enter memakai tombol submit PERTAMA form (default
    // button), termasuk <button> tanpa type; formaction-nya mengalahkan action form. Submitter
    // null dari klik non-submit SPA/requestSubmit() bukan Enter: tujuan aslinya action form,
    // jadi default button se-origin tidak boleh menutupi action lintas-origin.
    if (raw === null && implicit && form) {
      var subs = document.querySelectorAll('button,input');
      for (var i = 0; i < subs.length; i++) {
        if (subs[i].form === form && isSubmit(subs[i])) { raw = subs[i].getAttribute('formaction'); break; }
      }
    }
    if (raw === null && form) raw = form.getAttribute('action');
    if (raw === null || raw === '') return true;
    try { return new URL(raw, document.baseURI).origin === location.origin; } catch (e) { return false; }
  }
  function commonDepth(a, b) {
    var seen = [], n = b;
    while (n) { seen.push(n); n = n.parentElement; }
    n = a;
    var d = 0;
    while (n) {
      var i = seen.indexOf(n);
      if (i >= 0) return d + i;
      n = n.parentElement; d++;
    }
    return 999;
  }
  function loginContext(el) {
    var roots = [], f = formOf(el), n = el.parentElement;
    if (f) roots = [f];
    else while (n && n.tagName !== 'BODY' && roots.length < 4) { roots.push(n); n = n.parentElement; }
    for (var i = 0; i < roots.length; i++) {
      var r = roots[i];
      var text = (attr(r, 'id') + ' ' + attr(r, 'class') + ' ' + attr(r, 'action') + ' ' +
        attr(r, 'aria-label')).toLowerCase();
      var els = r.querySelectorAll ? r.querySelectorAll('button,h1,h2,h3,legend,label') : [];
      for (var j = 0; j < els.length; j++) text += ' ' + ((els[j].innerText || els[j].textContent || '') + '').toLowerCase();
      var ins = r.querySelectorAll ? r.querySelectorAll('input') : [];
      for (var k = 0; k < ins.length; k++) {
        if ((ins[k].type || '').toLowerCase() === 'submit') text += ' ' + ((ins[k].value || '') + '').toLowerCase();
      }
      text = text.replace(/[_-]+/g, ' ');
      // kata utuh: "masukkan email" bukan "masuk", "author" bukan "auth"
      if (/login|log in|sign ?in|(^|[^a-z])masuk([^a-z]|$)/.test(text)) return true;
      if (/newsletter|subscri|langganan|coupon|kupon|promo|voucher|search|(^|[^a-z])cari([^a-z]|$)/.test(text)) return false;
      if (/(^|[^a-z])(account|akun|auth|continue|lanjut|lanjutkan|selanjutnya|next|berikutnya)([^a-z]|$)/.test(text)) return true;
    }
    return false;
  }
  function pickUser(pw) {
    var all = inputs(document, 'input'), pwForm = formOf(pw), cands = [], loose = [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el === pw) continue;
      var score = userScore(el);
      if (score < 0) continue;
      if (pwForm) {
        if (formOf(el) !== pwForm) {
          if (!formOf(el) && score >= 90) loose.push({ el: el, score: score, idx: i, depth: 0 });
          continue;
        }
      } else if (formOf(el)) continue;
      else if (score < 70 && el.closest) {
        var bar = el.closest('header,nav,[role="search"],[role="banner"]');
        if (bar && !bar.contains(pw)) continue; // kotak tak bernama di header bukan username
      }
      cands.push({ el: el, score: score, idx: i, depth: pwForm ? 0 : commonDepth(el, pw) });
    }
    if (pwForm && !cands.length) cands = loose;
    if (!pwForm && cands.length) {
      var min = 999;
      for (var m = 0; m < cands.length; m++) if (cands[m].depth < min) min = cands[m].depth;
      cands = cands.filter(function (c) { return c.depth <= min + 1; });
    }
    var best = null, bestScore = -1, pwIdx = all.indexOf(pw);
    for (var j = 0; j < cands.length; j++) {
      var c = cands[j], before = c.idx < pwIdx;
      if (!before && c.score < 70) continue;
      var s = c.score + (before ? 20 : 0) - Math.min(Math.abs(c.idx - pwIdx), 10);
      if (s > bestScore) { bestScore = s; best = c.el; }
    }
    return best;
  }
  function usernameFor(pw) {
    var user = pickUser(pw);
    return user ? (user.value || '') : '';
  }
  function pickUserOnly(scope, trigger) {
    var all = inputs(scope, 'input'), best = null, bestScore = -1;
    var triggerForm = trigger && trigger.tagName !== 'FORM' ? formOf(trigger) : trigger;
    var depths = [], minDepth = 999;
    for (var d = 0; d < all.length; d++) {
      depths[d] = trigger && !triggerForm ? commonDepth(all[d], trigger) : 0;
      if (userScore(all[d]) >= 70 && depths[d] < minDepth) minDepth = depths[d];
    }
    for (var i = 0; i < all.length; i++) {
      var el = all[i], score = userScore(el);
      if (score < 70) continue;
      if (trigger && trigger.tagName === 'INPUT' && el !== trigger) continue;
      if (triggerForm && formOf(el) !== triggerForm) continue;
      if (!triggerForm && depths[i] > minDepth + 1) continue;
      if (score < 90 && !loginContext(el)) continue;
      if (score > bestScore) { bestScore = score; best = el; }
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
  function collect(scope, trigger, submitter, implicit) {
    var pws = inputs(scope, 'input[type="password"]');
    var filled = [];
    for (var i = 0; i < pws.length; i++) if (pws[i].value) filled.push(pws[i]);
    if (filled.length) {
      var pw = filled[0], kind = 'login';
      for (var j = 0; j < filled.length; j++) {
        if (ac(filled[j]).indexOf('new-password') >= 0) { pw = filled[j]; kind = 'new'; break; }
      }
      if (kind === 'login' && pws.length >= 2) kind = 'new'; // dua field password tanpa autocomplete: pola daftar/ganti
      if (!actionOk(formOf(pw), submitter, implicit)) return;
      send(kind, usernameFor(pw), pw.value);
      return;
    }
    // multi-langkah: belum ada password di dokumen, kirim username saja untuk pending native per tab+origin.
    // Wajib bukti username/login yang sama seperti autofill; kotak cari/newsletter/kupon tidak jadi pending.
    if (inputs(document, 'input[type="password"]').length) return;
    var userEl = pickUserOnly(scope, trigger);
    var user = userEl ? (userEl.value || '') : '';
    if (user && actionOk(formOf(userEl), submitter, implicit)) send('user', user, '');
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
    collect(e.target && e.target.querySelectorAll ? e.target : document, e.target, e.submitter || null);
  }, true);
  var LOGIN_TEXT = /(masuk|login|log in|sign in|daftar|register|sign up|buat akun|lanjut|continue|next|berikutnya)/i;
  document.addEventListener('click', function (e) {
    if (!e.isTrusted) return;
    var el = targetOf(e);
    var btn = el && el.closest ? el.closest('button,input[type="submit"],input[type="image"],[role="button"]') : null;
    if (!btn || !visible(btn)) return;
    var inForm = !!formOf(btn); // termasuk tombol luar form yang nempel lewat form="id"
    // v0.36.638: di dalam form klik dinilai isSubmit() yang sama dengan Enter/autofill:
    // <button type="submt"> (type invalid) adalah submit sungguhan, formaction lintas-origin-nya
    // wajib dinilai. Di luar form, submit/image eksplisit tetap submitLike seperti sebelum 638
    // (login SPA tanpa form, tombol ikon tanpa teks login); button lain lewat gerbang teks di bawah.
    var t = (btn.getAttribute('type') || '').toLowerCase();
    var submitLike = inForm ? isSubmit(btn) : (t === 'submit' || t === 'image');
    if (!submitLike) {
      // SPA tanpa form: hanya tombol yang teksnya jelas masuk/daftar/lanjut, supaya tombol "lihat password" dsb. tidak memicu
      var text = (btn.innerText || btn.value || btn.getAttribute('aria-label') || '').trim();
      if (text.length > 40 || !LOGIN_TEXT.test(text)) return;
    }
    collect(formOf(btn) || scopeOf(btn), btn, submitLike ? btn : null);
  }, true);
  // v0.36.407: sinyal fokus field login buat bar native "Isi password". Hanya sinyal: tanpa nilai field, tanpa tahu
  // vault punya entri apa (bar-nya netral; ketuk user baru unlock/pemilih). Halaman bisa memalsukan pesan ini lewat
  // jembatan, jadi hasil terburuknya hanya bar non-modal berkedip, ditahan rem transisi native.
  function loginField(el) {
    if (!el || el.tagName !== 'INPUT' || el.readOnly || !visible(el)) return false;
    if (el.getRootNode && el.getRootNode() !== document) return false; // shadow DOM tidak bisa diisi probe/isi
    var t = (el.type || '').toLowerCase();
    if (t === 'password') return !hasTok(el, 'new-password') && !hasTok(el, 'one-time-code');
    var score = userScore(el);
    return score >= 90 || (score >= 70 && loginContext(el));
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
    if (t === 'password' || t === 'text' || t === 'email' || t === 'tel') collect(scopeOf(el), el, null, true); // hanya keydown Enter yang implisit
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
