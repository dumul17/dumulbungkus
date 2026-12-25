package app.dumulbungkus.browser.page

import android.webkit.WebView

/**
 * v0.36.257 (pecah BrowserActivity, cicilan aman): dua pagar halaman yang hanya memakai [WebView] yang diberikan (tanpa
 * state activity), dipindah apa adanya dari [BrowserActivity]. Perilaku dan skrip JS tidak berubah.
 */

/**
 * Penjaga media tab di latar. WebView.onPause() saja tidak menjamin media berhenti (YouTube mobile memang melanjutkan audio saat
 * halaman tak terlihat), jadi dijeda eksplisit sebelum WebView ditahan atau dititipkan.
 */
internal object MediaHold {
    /**
     * v0.36.137: jeda semua <video>/<audio> di dokumen utama [w]. Iframe (mis. pemutar tersemat) tidak terjangkau dari sini.
     */
    fun pause(w: WebView) {
        // v0.36.157 (audit #1): bukan hanya sekali tembak. Selama tahan, pendengar `play`/`playing` (fase tangkap, jadi menjangkau media
        // yang baru ditambahkan: playlist maju sendiri, autoplay berikutnya) menjeda lagi media yang mulai tanpa gestur user.
        // Ketukan user sendiri lolos (userActivation aktif), jadi tidak pernah mengunci pemutar kalau [release] terlewat.
        runCatching {
            w.evaluateJavascript(
                "(function(){var d=document;window.__dumulHold=true;" +
                    "if(!window.__dumulHoldL){window.__dumulHoldL=function(ev){if(!window.__dumulHold)return;" +
                    "var u=navigator.userActivation;if(u&&u.isActive)return;" +
                    "var t=ev.target;if(t&&t.pause){try{t.pause()}catch(e){}}};" +
                    "d.addEventListener('play',window.__dumulHoldL,true);d.addEventListener('playing',window.__dumulHoldL,true)}" +
                    "d.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})})()",
                null,
            )
        }
    }

    /** v0.36.157: tab tampil lagi; media boleh mulai seperti biasa (lawan [pause]). */
    fun release(w: WebView) {
        runCatching { w.evaluateJavascript("window.__dumulHold=false", null) }
    }
}

/**
 * v0.36.238/v0.36.240: probe isi dokumen sekali jalan, satu evaluateJavascript untuk dua pagar.
 * Status: "busy" masih memuat, "empty" kosong polos, "ok" sehat tanpa penanda loading,
 * "feed:<len>" artikel feed sudah ada, "skeleton:<len>" penanda loading ada tapi artikel nol,
 * "overlay" dialog/modal terlihat, "active" user sedang berinteraksi (fokus isian, seleksi teks,
 * aktivasi ketukan, atau sudah menggulir jauh).
 * SPA seperti Facebook bisa mengosongkan dokumennya atau meninggalkan skeleton selagi dijeda/ditinggalkan
 * sementara renderer-nya tetap hidup, jadi pagar render-gone tidak kena dan reload() biasa tidak memulihkan.
 *
 * v0.36.615: teks tipis saja bukan bukti nyangkut. Beranda yang dibuka overlay foto/komentar, atau feed
 * berisi gambar besar dengan teks sedikit (diagnosa thin:154, scrollHeight ribuan px, gambar besar ada),
 * dulu dinyatakan thin dua kali lalu dimuat segar di tengah user membaca. Overlay/interaksi/media besar
 * yang terlihat sekarang menang atas skeleton/thin; placeholder polos tanpa itu semua tetap thin/skeleton.
 * Bukti terlihatnya ketat: opacity leluhur ikut dicek (dialog/gambar di induk opacity:0 bukan terlihat),
 * strip dialog di bawah 160px (banner "buka aplikasi") bukan overlay, dan media besar harus terbukti
 * termuat (img naturalWidth, video readyState) — gambar gagal muat bukan bukti feed sehat.
 */
internal object DocProbe {
    fun run(w: WebView, act: (String) -> Unit) {
        val u = w.url.orEmpty()
        if (!u.startsWith("http")) { act("ok"); return }
        w.evaluateJavascript(
            "(function(){if(document.readyState!=='complete')return'busy';var b=document.body;if(!b)return'empty';" +
                "var t=(b.innerText||'').trim().length;" +
                "if(Array.prototype.some.call(b.querySelectorAll('article,[role=\"article\"]')," +
                "function(a){return(a.innerText||'').trim().length>=40}))return'feed:'+t;" +
                "var vis=function(e){var r=e.getBoundingClientRect(),s=getComputedStyle(e);" +
                "if(!(r.width>=80&&r.height>=80&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth" +
                "&&s.display!=='none'&&s.visibility!=='hidden'))return false;" +
                "for(var n=e;n;n=n.parentElement){var cs=getComputedStyle(n);" +
                "if(cs.display==='none'||cs.contentVisibility==='hidden'||!(+cs.opacity>0.01))return false}return true};" +
                "if(Array.prototype.some.call(b.querySelectorAll('[role=\"dialog\"],[aria-modal=\"true\"]')," +
                "function(e){return vis(e)&&e.getBoundingClientRect().height>=160}))return'overlay';" +
                "var ae=document.activeElement;" +
                "if(ae&&(ae.isContentEditable||ae.tagName==='INPUT'||ae.tagName==='TEXTAREA'||ae.tagName==='SELECT'))return'active';" +
                "var sel=getSelection();if(sel&&!sel.isCollapsed&&String(sel).trim())return'active';" +
                "if(navigator.userActivation&&navigator.userActivation.isActive)return'active';" +
                "if(scrollY>innerHeight)return'active';" +
                "var loaded=function(e){return e.tagName==='IMG'?(e.complete&&e.naturalWidth>0&&e.naturalHeight>0)" +
                ":e.tagName==='VIDEO'?(e.readyState>=2&&e.videoWidth>0&&e.videoHeight>0)" +
                ":(e.width>=160&&e.height>=160)};" +
                "var big=0;Array.prototype.forEach.call(b.querySelectorAll('img,video,canvas'),function(e){" +
                "var r=e.getBoundingClientRect();if(r.width>=160&&r.height>=160&&loaded(e)&&vis(e))big++});" +
                "if(big>=1)return'ok';" +
                "if(b.querySelector('[aria-busy=\"true\"],[role=\"progressbar\"]'))return'skeleton:'+t;" +
                "var m=b.querySelector('video,canvas,img,iframe');" +
                "if(!m&&(b.children.length===0||t===0))return'empty';" +
                "return(t<400&&!b.querySelector('input[type=\"password\"]'))?'thin:'+t:'ok'})()",
        ) { raw -> act(raw?.trim('"') ?: "ok") }
    }
}
