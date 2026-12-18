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
 * "feed:<len>" artikel feed sudah ada, "skeleton:<len>" penanda loading ada tapi artikel nol.
 * SPA seperti Facebook bisa mengosongkan dokumennya atau meninggalkan skeleton selagi dijeda/ditinggalkan
 * sementara renderer-nya tetap hidup, jadi pagar render-gone tidak kena dan reload() biasa tidak memulihkan.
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
                "if(b.querySelector('[aria-busy=\"true\"],[role=\"progressbar\"]'))return'skeleton:'+t;" +
                "var m=b.querySelector('video,canvas,img,iframe');" +
                "if(!m&&(b.children.length===0||t===0))return'empty';" +
                "return(t<400&&!b.querySelector('input[type=\"password\"]'))?'thin:'+t:'ok'})()",
        ) { raw -> act(raw?.trim('"') ?: "ok") }
    }
}
