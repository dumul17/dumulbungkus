package app.dumulbungkus.browser.page

/**
 * v0.36.249 (pecah BrowserActivity, langkah 1): skrip JS satu-kali yang dijalankan lewat evaluateJavascript, dipindah dari
 * companion [BrowserActivity] tanpa mengubah isinya. Murni string, tidak menyentuh Android.
 */
object PageScripts {
    /**
     * v0.36.57: alamat `<video>` berciri iklan: berulang (loop) dan tanpa suara, tanpa kontrol, dan (di iframe satu-situs, atau di
     * halaman utama kalau juga autoplay). Menelusuri iframe yang bisa dibaca (about:blank dan satu situs); yang lintas situs tidak.
     * Hasil: JSON `["alamat", ...]`.
     */
    const val AD_JS =
        "(function(){var o=[];function W(d,n){try{var v=d.querySelectorAll('video');for(var i=0;i<v.length;i++){var e=v[i];" +
            "if(!(e.loop&&(e.muted||e.defaultMuted)&&!e.controls&&(n>0||e.autoplay)))continue;" +
            "var u=e.currentSrc||e.src||'';if(!/^https?:/i.test(u)){var s=e.querySelector('source');u=s?s.src:'';}" +
            "if(/^https?:/i.test(u))o.push(u);}" +
            "var f=d.querySelectorAll('iframe');for(var j=0;j<f.length&&n<4;j++){try{var c=f[j].contentDocument;if(c)W(c,n+1);}catch(x){}}" +
            "}catch(x){}}W(document,0);return JSON.stringify(o);})()"

    /** Hasil: JSON `[["alamat","v"|"a"], ...]` untuk elemen media di halaman utama (iframe lintas situs tidak terbaca). */
    const val SCAN_JS =
        "(function(){var r=[];function add(u,t){if(u&&/^https?:/i.test(u))r.push([u,t]);}" +
            "document.querySelectorAll('video,audio').forEach(function(m){var t=m.tagName.toLowerCase()==='audio'?'a':'v';" +
            "add(m.currentSrc,t);add(m.src,t);" +
            "m.querySelectorAll('source').forEach(function(s){add(s.src,t);});});" +
            "return JSON.stringify(r);})()"
}
